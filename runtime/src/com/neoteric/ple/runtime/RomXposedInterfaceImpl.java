package com.neoteric.ple.runtime;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import java.io.FileNotFoundException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.util.concurrent.ConcurrentHashMap;

import io.github.libxposed.api.XposedInterface;

final class RomXposedInterfaceImpl implements XposedInterface {
    private final Context mAppContext;
    private final ApplicationInfo mModuleAppInfo;
    private final ConcurrentHashMap<String, SharedPreferences> mPrefsCache =
            new ConcurrentHashMap<>();

    RomXposedInterfaceImpl(Context appContext, ApplicationInfo moduleAppInfo) {
        mAppContext = appContext;
        mModuleAppInfo = moduleAppInfo;
    }

    @Override
    public int getApiVersion() {
        return API_102;
    }

    @Override
    public String getFrameworkName() {
        return "Neoteric Native Hook";
    }

    @Override
    public String getFrameworkVersion() {
        return "1.0";
    }

    @Override
    public long getFrameworkVersionCode() {
        return 100L;
    }

    @Override
    public long getFrameworkProperties() {
        return PROP_CAP_REMOTE;
    }

    @Override
    public HookBuilder hook(Executable origin) {
        return new HookBuilderImpl(origin);
    }

    @Override
    public HookBuilder hookClassInitializer(Class<?> origin) {
        return new NoOpHookBuilder();
    }

    @Override
    public boolean deoptimize(Executable executable) {
        return RomHookDispatcher.deoptimize(executable);
    }

    @Override
    public Invoker<?, Method> getInvoker(Method method) {
        return RomHookDispatcher.createMethodInvoker(method);
    }

    @Override
    public <T> CtorInvoker<T> getInvoker(Constructor<T> constructor) {
        return RomHookDispatcher.createCtorInvoker(constructor);
    }

    @Override
    public void log(int priority, String tag, String msg) {
        Log.println(priority, tag != null ? tag : "PLEnhanced", msg != null ? msg : "");
    }

    @Override
    public void log(int priority, String tag, String msg, Throwable tr) {
        String body = (msg != null ? msg : "")
                + (tr != null ? "\n" + Log.getStackTraceString(tr) : "");
        Log.println(priority, tag != null ? tag : "PLEnhanced", body);
    }

    @Override
    public ApplicationInfo getModuleApplicationInfo() {
        return mModuleAppInfo;
    }

    @Override
    public SharedPreferences getRemotePreferences(String group) {
        String key = (group != null) ? group : "default";
        return mPrefsCache.computeIfAbsent(key, k -> new RemotePrefsClient(mAppContext));
    }

    @Override
    public String[] listRemoteFiles() {
        return new String[0];
    }

    @Override
    public ParcelFileDescriptor openRemoteFile(String name) throws FileNotFoundException {
        throw new FileNotFoundException("Remote file not available: " + name);
    }

    private static final class HookBuilderImpl implements HookBuilder {
        private final Executable mTarget;
        private int mPriority = PRIORITY_DEFAULT;
        private ExceptionMode mExceptionMode = ExceptionMode.DEFAULT;
        private String mId;

        HookBuilderImpl(Executable target) {
            mTarget = target;
        }

        @Override
        public HookBuilder setPriority(int priority) {
            mPriority = priority;
            return this;
        }

        @Override
        public HookBuilder setExceptionMode(ExceptionMode mode) {
            mExceptionMode = mode != null ? mode : ExceptionMode.DEFAULT;
            return this;
        }

        @Override
        public HookBuilder setId(String id) {
            mId = id;
            return this;
        }

        @Override
        public HookHandle intercept(Hooker hooker) {
            return RomHookDispatcher.registerHook(mTarget, mPriority, mExceptionMode, mId, hooker);
        }
    }

    private static final class NoOpHookBuilder implements HookBuilder {
        private String mId;

        @Override
        public HookBuilder setPriority(int priority) { return this; }

        @Override
        public HookBuilder setExceptionMode(ExceptionMode mode) { return this; }

        @Override
        public HookBuilder setId(String id) {
            mId = id;
            return this;
        }

        @Override
        public HookHandle intercept(Hooker hooker) {
            return new HookHandle() {
                @Override public Executable getExecutable() { return null; }
                @Override public void unhook() {}
                @Override public String getId() { return mId; }
                @Override public HookHandle replaceHook(Hooker h) { return this; }
            };
        }
    }
}
