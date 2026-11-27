package com.neoteric.ple.runtime;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * SharedPreferences implementation backed by PixelLauncherEnhanced's exported
 * {@code ModulePrefsProvider} ContentProvider, replacing LSPosed's remote preferences IPC.
 */
final class RemotePrefsClient implements SharedPreferences {
    private static final String TAG = "PLEHookRuntime";
    private static final String AUTHORITY = "com.drdisagree.pixellauncherenhanced.prefs";
    private static final String METHOD_READ = "read";
    private static final String CHANGES_PATH = "changed";
    private static final String KEY_VALUES = "values";
    private static final String KEY_REMOVED = "removed";

    private static final Uri PROVIDER_URI = Uri.parse("content://" + AUTHORITY);
    private static final Uri CHANGES_URI = PROVIDER_URI.buildUpon().appendPath(CHANGES_PATH).build();

    private final Context mContext;
    private final ConcurrentHashMap<String, Object> mValues = new ConcurrentHashMap<>();
    private final CopyOnWriteArraySet<OnSharedPreferenceChangeListener> mListeners =
            new CopyOnWriteArraySet<>();
    private final Handler mBgHandler;

    RemotePrefsClient(Context context) {
        mContext = context;
        HandlerThread thread = new HandlerThread("ple-prefs-sync");
        thread.start();
        mBgHandler = new Handler(thread.getLooper());
        refreshKey(null, /*notifyListeners=*/ false);
        registerObserver();
    }

    private void registerObserver() {
        try {
            ContentObserver observer = new ContentObserver(mBgHandler) {
                @Override
                public void onChange(boolean selfChange, Uri uri) {
                    String key = extractChangedKey(uri);
                    refreshKey(key, /*notifyListeners=*/ true);
                }
            };
            mContext.getContentResolver().registerContentObserver(CHANGES_URI, true, observer);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to register prefs ContentObserver", t);
        }
    }

    private static String extractChangedKey(Uri uri) {
        if (uri == null) return null;
        List<String> segments = uri.getPathSegments();
        if (segments != null && segments.size() >= 2 && CHANGES_PATH.equals(segments.get(0))) {
            return segments.get(1);
        }
        return null;
    }

    @SuppressWarnings("deprecation")
    private void refreshKey(String key, boolean notifyListeners) {
        Bundle result;
        try {
            result = mContext.getContentResolver().call(PROVIDER_URI, METHOD_READ, key, null);
        } catch (Throwable t) {
            Log.d(TAG, "ModulePrefsProvider read deferred: " + t.getMessage());
            return;
        }
        if (result == null) {
            return;
        }

        Bundle valuesBundle = result.getBundle(KEY_VALUES);
        ArrayList<String> removed = result.getStringArrayList(KEY_REMOVED);
        Set<String> changedKeys = new HashSet<>();

        if (key == null) {
            Set<String> incomingKeys = valuesBundle != null ? valuesBundle.keySet() : Collections.emptySet();
            for (String existing : new ArrayList<>(mValues.keySet())) {
                if (!incomingKeys.contains(existing)) {
                    mValues.remove(existing);
                    changedKeys.add(existing);
                }
            }
        }

        if (removed != null) {
            for (String rem : removed) {
                if (mValues.remove(rem) != null) {
                    changedKeys.add(rem);
                }
            }
        }

        if (valuesBundle != null) {
            for (String k : valuesBundle.keySet()) {
                Object raw = valuesBundle.get(k);
                Object decoded = decodeValue(raw);
                if (decoded == null) {
                    if (mValues.remove(k) != null) {
                        changedKeys.add(k);
                    }
                } else {
                    Object prev = mValues.put(k, decoded);
                    if (!decoded.equals(prev)) {
                        changedKeys.add(k);
                    }
                }
            }
        }

        if (notifyListeners && !changedKeys.isEmpty()) {
            for (String changedKey : changedKeys) {
                for (OnSharedPreferenceChangeListener listener : mListeners) {
                    try {
                        listener.onSharedPreferenceChanged(this, changedKey);
                    } catch (Throwable t) {
                        Log.w(TAG, "Prefs listener threw for key=" + changedKey, t);
                    }
                }
            }
        }
    }

    private static Object decodeValue(Object raw) {
        if (raw instanceof ArrayList<?> list) {
            Set<String> set = new HashSet<>();
            for (Object item : list) {
                if (item instanceof String s) {
                    set.add(s);
                }
            }
            return Collections.unmodifiableSet(set);
        }
        return raw;
    }

    @Override
    public Map<String, ?> getAll() {
        return new HashMap<>(mValues);
    }

    @Override
    public String getString(String key, String defValue) {
        if (key == null) return defValue;
        Object v = mValues.get(key);
        return (v instanceof String s) ? s : defValue;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Set<String> getStringSet(String key, Set<String> defValues) {
        if (key == null) return defValues;
        Object v = mValues.get(key);
        return (v instanceof Set<?> set) ? new HashSet<>((Set<String>) set) : defValues;
    }

    @Override
    public int getInt(String key, int defValue) {
        if (key == null) return defValue;
        Object v = mValues.get(key);
        return (v instanceof Integer i) ? i : defValue;
    }

    @Override
    public long getLong(String key, long defValue) {
        if (key == null) return defValue;
        Object v = mValues.get(key);
        return (v instanceof Long l) ? l : defValue;
    }

    @Override
    public float getFloat(String key, float defValue) {
        if (key == null) return defValue;
        Object v = mValues.get(key);
        return (v instanceof Float f) ? f : defValue;
    }

    @Override
    public boolean getBoolean(String key, boolean defValue) {
        if (key == null) return defValue;
        Object v = mValues.get(key);
        return (v instanceof Boolean b) ? b : defValue;
    }

    @Override
    public boolean contains(String key) {
        return key != null && mValues.containsKey(key);
    }

    @Override
    public Editor edit() {
        throw new UnsupportedOperationException("Remote preferences are read-only");
    }

    @Override
    public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
        if (listener != null) {
            mListeners.add(listener);
        }
    }

    @Override
    public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
        if (listener != null) {
            mListeners.remove(listener);
        }
    }
}
