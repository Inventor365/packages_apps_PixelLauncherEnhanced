package com.neoteric.ple.runtime;

import android.util.Log;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.error.HookFailedError;

final class RomHookDispatcher {
    private static final String TAG = "PLEHookRuntime";
    private static final Object[] EMPTY_ARGS = new Object[0];

    private static volatile boolean sEnabled = false;
    private static Method sEnableForProcess;
    private static Method sHookMethod;
    private static MethodHandle sInvokeOriginalHandle;
    private static Method sDeoptimizeMethod;

    private static final ConcurrentHashMap<Long, HookSlot> sSlotsById = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Executable, Long> sIdsByExecutable = new ConcurrentHashMap<>();

    private RomHookDispatcher() {}

    static synchronized boolean ensureEnabled() {
        if (sEnabled) {
            return true;
        }
        try {
            Class<?> bridge = Class.forName("dalvik.system.ArtHookBridge");
            sEnableForProcess = bridge.getDeclaredMethod("enableForProcess", Method.class);
            sHookMethod = bridge.getDeclaredMethod("hookMethod", Executable.class);
            Method invokeOriginal = bridge.getDeclaredMethod(
                    "invokeOriginal", long.class, Object.class, Object[].class);
            sInvokeOriginalHandle = MethodHandles.lookup()
                    .unreflect(invokeOriginal)
                    .asType(MethodType.methodType(
                            Object.class, long.class, Object.class, Object.class));
            sDeoptimizeMethod = bridge.getDeclaredMethod("deoptimizeMethod", Executable.class);

            Method dispatchMethod = RomHookDispatcher.class.getDeclaredMethod(
                    "dispatchHook", long.class, Object.class, Object[].class);
            boolean ok = Boolean.TRUE.equals(sEnableForProcess.invoke(null, dispatchMethod));
            sEnabled = ok;
            return ok;
        } catch (Throwable t) {
            Log.e(TAG, "Failed to initialize ArtHookBridge", t);
            return false;
        }
    }

    static XposedInterface.HookHandle registerHook(
            Executable target,
            int priority,
            XposedInterface.ExceptionMode exceptionMode,
            String id,
            XposedInterface.Hooker hooker) {
        if (target == null || hooker == null) {
            throw new IllegalArgumentException("target and hooker must be non-null");
        }
        if (!ensureEnabled()) {
            throw new HookFailedError("Native ART hook bridge is not enabled");
        }

        Long existingId = sIdsByExecutable.get(target);
        long hookId;
        if (existingId != null) {
            hookId = existingId;
        } else {
            try {
                hookId = (Long) sHookMethod.invoke(null, target);
            } catch (Throwable t) {
                throw new HookFailedError("Failed to hook " + target, t);
            }
            if (hookId <= 0L) {
                throw new HookFailedError("Unsupported hook target: " + target);
            }
            Long raced = sIdsByExecutable.putIfAbsent(target, hookId);
            if (raced != null) {
                hookId = raced;
            }
        }

        HookSlot slot = sSlotsById.computeIfAbsent(hookId, k -> new HookSlot(k, target));
        HookEntry entry = new HookEntry(priority, exceptionMode, id, hooker);
        slot.add(entry);
        return new HookHandleImpl(slot, entry);
    }

    static boolean deoptimize(Executable target) {
        if (target == null || !ensureEnabled()) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(sDeoptimizeMethod.invoke(null, target));
        } catch (Throwable t) {
            Log.w(TAG, "deoptimize failed for " + target, t);
            return false;
        }
    }

    static Object invokeOriginal(long hookId, Object thisObject, Object[] args) throws Throwable {
        Object argArray = (args != null) ? args : EMPTY_ARGS;
        return sInvokeOriginalHandle.invokeExact(hookId, thisObject, argArray);
    }

    /**
     * Entry point invoked directly by ART's {@code rom_hook::TryDispatchHook}.
     */
    public static Object dispatchHook(long hookId, Object thisObject, Object[] args) throws Throwable {
        HookSlot slot = sSlotsById.get(hookId);
        Object[] safeArgs = (args != null) ? args : EMPTY_ARGS;
        if (slot == null) {
            return invokeOriginal(hookId, thisObject, safeArgs);
        }
        HookEntry[] snapshot = slot.snapshot();
        if (snapshot.length == 0) {
            return invokeOriginal(hookId, thisObject, safeArgs);
        }
        ChainImpl chain = new ChainImpl(slot.executable, hookId, snapshot, 0, thisObject, safeArgs);
        return chain.proceed();
    }

    static XposedInterface.Invoker<?, Method> createMethodInvoker(Method method) {
        return new MethodInvokerImpl(method);
    }

    static <T> XposedInterface.CtorInvoker<T> createCtorInvoker(Constructor<T> ctor) {
        return new CtorInvokerImpl<>(ctor);
    }

    private static Object invokeExecutableWithType(
            Executable executable,
            XposedInterface.Invoker.Type type,
            Object thisObject,
            Object[] args) throws InvocationTargetException, IllegalAccessException {
        Object[] safeArgs = (args != null) ? args : EMPTY_ARGS;
        Long hookId = sIdsByExecutable.get(executable);
        try {
            if (hookId != null) {
                if (type instanceof XposedInterface.Invoker.Type.Chain chainType) {
                    HookSlot slot = sSlotsById.get(hookId);
                    if (slot != null) {
                        HookEntry[] filtered = slot.snapshotUpToPriority(chainType.maxPriority());
                        if (filtered.length > 0) {
                            ChainImpl chain = new ChainImpl(
                                    executable, hookId, filtered, 0, thisObject, safeArgs);
                            return chain.proceed();
                        }
                    }
                }
                return invokeOriginal(hookId, thisObject, safeArgs);
            }
            if (executable instanceof Method m) {
                m.setAccessible(true);
                return m.invoke(thisObject, safeArgs);
            }
            throw new IllegalArgumentException("Unhooked constructor cannot be invoked directly on existing instance");
        } catch (InvocationTargetException | IllegalAccessException | IllegalArgumentException e) {
            throw e;
        } catch (Throwable t) {
            throw new InvocationTargetException(t);
        }
    }

    private static final class HookEntry {
        final int priority;
        final XposedInterface.ExceptionMode exceptionMode;
        final String id;
        volatile XposedInterface.Hooker hooker;
        volatile boolean active = true;

        HookEntry(int priority, XposedInterface.ExceptionMode exceptionMode,
                  String id, XposedInterface.Hooker hooker) {
            this.priority = priority;
            this.exceptionMode = exceptionMode != null
                    ? exceptionMode : XposedInterface.ExceptionMode.DEFAULT;
            this.id = id;
            this.hooker = hooker;
        }
    }

    private static final class HookSlot {
        final long hookId;
        final Executable executable;
        private final CopyOnWriteArrayList<HookEntry> entries = new CopyOnWriteArrayList<>();

        HookSlot(long hookId, Executable executable) {
            this.hookId = hookId;
            this.executable = executable;
        }

        synchronized void add(HookEntry entry) {
            int insertAt = entries.size();
            for (int i = 0; i < entries.size(); i++) {
                if (entry.priority > entries.get(i).priority) {
                    insertAt = i;
                    break;
                }
            }
            entries.add(insertAt, entry);
        }

        synchronized void remove(HookEntry entry) {
            entry.active = false;
            entries.remove(entry);
        }

        HookEntry[] snapshot() {
            return entries.toArray(new HookEntry[0]);
        }

        HookEntry[] snapshotUpToPriority(int maxPriority) {
            HookEntry[] all = entries.toArray(new HookEntry[0]);
            int count = 0;
            for (HookEntry e : all) {
                if (e.active && e.priority <= maxPriority) {
                    count++;
                }
            }
            HookEntry[] filtered = new HookEntry[count];
            int idx = 0;
            for (HookEntry e : all) {
                if (e.active && e.priority <= maxPriority) {
                    filtered[idx++] = e;
                }
            }
            return filtered;
        }
    }

    private static final class HookHandleImpl implements XposedInterface.HookHandle {
        private final HookSlot slot;
        private final HookEntry entry;

        HookHandleImpl(HookSlot slot, HookEntry entry) {
            this.slot = slot;
            this.entry = entry;
        }

        @Override
        public Executable getExecutable() {
            return slot.executable;
        }

        @Override
        public void unhook() {
            slot.remove(entry);
        }

        @Override
        public String getId() {
            return entry.id;
        }

        @Override
        public XposedInterface.HookHandle replaceHook(XposedInterface.Hooker hooker) {
            if (hooker == null) {
                throw new IllegalArgumentException("hooker must be non-null");
            }
            entry.hooker = hooker;
            return this;
        }
    }

    private static final class ChainImpl implements XposedInterface.Chain {
        private final Executable executable;
        private final long hookId;
        private final HookEntry[] entries;
        private final int index;
        private final Object thisObject;
        private final Object[] args;

        ChainImpl(Executable executable, long hookId, HookEntry[] entries,
                  int index, Object thisObject, Object[] args) {
            this.executable = executable;
            this.hookId = hookId;
            this.entries = entries;
            this.index = index;
            this.thisObject = thisObject;
            this.args = args != null ? args : EMPTY_ARGS;
        }

        @Override
        public Executable getExecutable() {
            return executable;
        }

        @Override
        public Object getThisObject() {
            return thisObject;
        }

        @Override
        public List<Object> getArgs() {
            return Collections.unmodifiableList(Arrays.asList(args));
        }

        @Override
        public Object getArg(int i) {
            return args[i];
        }

        @Override
        public Object proceed() throws Throwable {
            return proceedWith(thisObject, args);
        }

        @Override
        public Object proceed(Object[] newArgs) throws Throwable {
            return proceedWith(thisObject, newArgs != null ? newArgs : EMPTY_ARGS);
        }

        @Override
        public Object proceedWith(Object newThis) throws Throwable {
            return proceedWith(newThis, args);
        }

        @Override
        public Object proceedWith(Object newThis, Object[] newArgs) throws Throwable {
            Object[] nextArgs = (newArgs != null) ? newArgs : EMPTY_ARGS;
            int nextIndex = index;
            while (nextIndex < entries.length && !entries[nextIndex].active) {
                nextIndex++;
            }
            if (nextIndex >= entries.length) {
                return invokeOriginal(hookId, newThis, nextArgs);
            }
            HookEntry current = entries[nextIndex];
            ChainImpl nextChain = new ChainImpl(
                    executable, hookId, entries, nextIndex + 1, newThis, nextArgs);
            if (current.exceptionMode == XposedInterface.ExceptionMode.PROTECTIVE) {
                try {
                    return current.hooker.intercept(nextChain);
                } catch (Throwable t) {
                    Log.w(TAG, "Protective hook threw in " + executable, t);
                    return nextChain.proceed();
                }
            }
            return current.hooker.intercept(nextChain);
        }
    }

    private static final class MethodInvokerImpl
            implements XposedInterface.Invoker<MethodInvokerImpl, Method> {
        private final Method method;
        private Type type = Type.Chain.FULL;

        MethodInvokerImpl(Method method) {
            this.method = method;
        }

        @Override
        public MethodInvokerImpl setType(Type type) {
            this.type = type != null ? type : Type.Chain.FULL;
            return this;
        }

        @Override
        public Object invoke(Object thisObject, Object... args)
                throws InvocationTargetException, IllegalArgumentException, IllegalAccessException {
            return invokeExecutableWithType(method, type, thisObject, args);
        }

        @Override
        public Object invokeSpecial(Object thisObject, Object... args)
                throws InvocationTargetException, IllegalArgumentException, IllegalAccessException {
            return invokeExecutableWithType(method, type, thisObject, args);
        }
    }

    private static final class CtorInvokerImpl<T> implements XposedInterface.CtorInvoker<T> {
        private final Constructor<T> ctor;
        private Type type = Type.Chain.FULL;

        CtorInvokerImpl(Constructor<T> ctor) {
            this.ctor = ctor;
        }

        @Override
        public XposedInterface.CtorInvoker<T> setType(Type type) {
            this.type = type != null ? type : Type.Chain.FULL;
            return this;
        }

        @Override
        public Object invoke(Object thisObject, Object... args)
                throws InvocationTargetException, IllegalArgumentException, IllegalAccessException {
            return invokeExecutableWithType(ctor, type, thisObject, args);
        }

        @Override
        public Object invokeSpecial(Object thisObject, Object... args)
                throws InvocationTargetException, IllegalArgumentException, IllegalAccessException {
            return invokeExecutableWithType(ctor, type, thisObject, args);
        }

        @Override
        @SuppressWarnings("unchecked")
        public T newInstance(Object... args)
                throws InvocationTargetException, IllegalArgumentException,
                IllegalAccessException, InstantiationException {
            return newInstanceSpecial(ctor.getDeclaringClass(), args);
        }

        @Override
        @SuppressWarnings("unchecked")
        public <U> U newInstanceSpecial(Class<U> subClass, Object... args)
                throws InvocationTargetException, IllegalArgumentException,
                IllegalAccessException, InstantiationException {
            Long hookId = sIdsByExecutable.get(ctor);
            if (hookId == null && subClass == ctor.getDeclaringClass()) {
                ctor.setAccessible(true);
                return (U) ctor.newInstance(args);
            }
            Object instance = allocateInstance(subClass);
            invoke(instance, args);
            return (U) instance;
        }

        private static Object allocateInstance(Class<?> cls) throws InstantiationException {
            try {
                Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
                Field f = unsafeClass.getDeclaredField("theUnsafe");
                f.setAccessible(true);
                Object unsafe = f.get(null);
                Method alloc = unsafeClass.getMethod("allocateInstance", Class.class);
                return alloc.invoke(unsafe, cls);
            } catch (Throwable t) {
                InstantiationException ex = new InstantiationException("Cannot allocate " + cls.getName());
                ex.initCause(t);
                throw ex;
            }
        }
    }
}
