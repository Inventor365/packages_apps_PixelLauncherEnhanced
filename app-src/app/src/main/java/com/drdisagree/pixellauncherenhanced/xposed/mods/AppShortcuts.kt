package com.drdisagree.pixellauncherenhanced.xposed.mods

import com.drdisagree.pixellauncherenhanced.xposed.reflection.getExtraFieldSilently
import com.drdisagree.pixellauncherenhanced.xposed.reflection.setExtraField
import android.app.ActivityOptions
import android.graphics.Rect
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.net.Uri
import android.os.Process
import android.os.UserHandle
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import com.drdisagree.pixellauncherenhanced.BuildConfig
import com.drdisagree.pixellauncherenhanced.R
import com.drdisagree.pixellauncherenhanced.data.common.Constants.POPUP_EDIT_APP
import com.drdisagree.pixellauncherenhanced.data.common.Constants.POPUP_KILL_APP
import com.drdisagree.pixellauncherenhanced.data.common.Constants.POPUP_UNINSTALL_APP
import com.drdisagree.pixellauncherenhanced.data.common.Constants.RECENTS_KILL_APP
import com.drdisagree.pixellauncherenhanced.data.common.Constants.RECENTS_LOCK_APP
import com.drdisagree.pixellauncherenhanced.data.common.Constants.RECENTS_UNINSTALL_APP
import com.drdisagree.pixellauncherenhanced.data.iconpack.IconPackManager
import com.drdisagree.pixellauncherenhanced.xposed.core.RootProxyClient.enqueueProxyCommand
import com.drdisagree.pixellauncherenhanced.xposed.core.ModuleRuntime.modRes
import com.drdisagree.pixellauncherenhanced.xposed.core.ModPack
import com.drdisagree.pixellauncherenhanced.xposed.mods.toolkit.InjectedResources
import com.drdisagree.pixellauncherenhanced.xposed.hook.findClass
import com.drdisagree.pixellauncherenhanced.xposed.reflection.callMethod
import com.drdisagree.pixellauncherenhanced.xposed.reflection.callMethodSilently
import com.drdisagree.pixellauncherenhanced.xposed.reflection.callStaticMethodSilently
import com.drdisagree.pixellauncherenhanced.xposed.reflection.getFieldSilently
import com.drdisagree.pixellauncherenhanced.xposed.hook.hookMethod
import com.drdisagree.pixellauncherenhanced.xposed.mods.toolkit.log
import com.drdisagree.pixellauncherenhanced.xposed.reflection.setField
import com.drdisagree.pixellauncherenhanced.xposed.reflection.setFieldSilently
import com.drdisagree.pixellauncherenhanced.xposed.utils.LockedApps
import com.drdisagree.pixellauncherenhanced.xposed.prefs.XPrefs.Xprefs
import com.drdisagree.pixellauncherenhanced.xposed.core.LoadedPackage
import java.lang.reflect.Constructor
import java.lang.reflect.Proxy
import java.util.stream.Stream

class AppShortcuts(context: Context) : ModPack(context) {

    private enum class Action(val iconRes: Int, val labelRes: Int) {
        EDIT(R.drawable.ic_edit, R.string.popup_edit),
        KILL(R.drawable.ic_kill_app, R.string.kill_app),
        UNINSTALL(R.drawable.ic_uninstall, R.string.uninstall_app),
        LOCK(R.drawable.ic_lock, R.string.lock_app),
        UNLOCK(R.drawable.ic_lock_open, R.string.unlock_app)
    }

    private var popupEditApp = false
    private var popupKillApp = false
    private var popupUninstallApp = false
    private var recentsKillApp = false
    private var recentsUninstallApp = false
    private var recentsLockApp = false

    private var appInfoShortcutClass: Class<*>? = null
    private var itemInfoClass: Class<*>? = null
    private var appInfoShortcutConstructor: Constructor<*>? = null
    private val popupFactories = HashMap<Action, Any>()

    override fun updatePrefs(vararg key: String) {
        Xprefs.apply {
            popupEditApp = getBoolean(POPUP_EDIT_APP, false)
            popupKillApp = getBoolean(POPUP_KILL_APP, false)
            popupUninstallApp = getBoolean(POPUP_UNINSTALL_APP, false)
            recentsKillApp = getBoolean(RECENTS_KILL_APP, false)
            recentsUninstallApp = getBoolean(RECENTS_UNINSTALL_APP, false)
            recentsLockApp = getBoolean(RECENTS_LOCK_APP, false)
        }
    }

    override fun handleLoadPackage(loadedPackage: LoadedPackage) {
        itemInfoClass = findClass("com.android.launcher3.model.data.ItemInfo", suppressError = true)
        appInfoShortcutClass = findClass(
            $$"com.android.launcher3.popup.SystemShortcut$AppInfo",
            suppressError = true
        ) ?: return
        appInfoShortcutConstructor = appInfoShortcutClass!!.declaredConstructors
            .filter { constructor -> constructor.parameterTypes.none { it.isPrimitive } }
            .minByOrNull { it.parameterTypes.size }
            ?.apply { isAccessible = true }
            ?: return

        appInfoShortcutClass
            .hookMethod("onClick")
            .runBefore { param ->
                val view = param.args[0] as? View ?: return@runBefore
                val action = param.thisObject.getExtraFieldSilently(ACTION_KEY) as? Action
                if (action == null) {
                    if (handleRecentsAppInfoClick(param.thisObject, view)) {
                        param.result = null
                    }
                    return@runBefore
                }

                findClass("com.android.launcher3.AbstractFloatingView", suppressError = true)
                    .callStaticMethodSilently(
                        "closeAllOpenViews",
                        param.thisObject.getFieldSilently("mTarget")
                    )
                performAction(
                    action,
                    view.context,
                    param.thisObject.getFieldSilently("mItemInfo")
                )
                if (action == Action.KILL) {
                    dismissTaskView(param.thisObject.getFieldSilently("mOriginalView") as? View)
                }
                param.result = null
            }

        findClass("com.android.launcher3.popup.SystemShortcut", suppressError = true)
            .hookMethod("setIconAndLabelFor", "setIconAndContentDescriptionFor")
            .runBefore { param ->
                val action = param.thisObject.getExtraFieldSilently(ACTION_KEY) as? Action
                    ?: return@runBefore
                val icon = runCatching { modRes.getDrawable(action.iconRes, null) }.getOrNull()
                    ?: return@runBefore
                val label = modRes.getString(action.labelRes)

                if (param.method.name == "setIconAndLabelFor") {
                    (param.args[0] as? View)?.background = icon
                    (param.args[1] as? TextView)?.text = label
                } else {
                    (param.args[0] as? ImageView)?.apply {
                        setImageDrawable(icon)
                        contentDescription = label
                    }
                }
                param.result = null
            }

        listOf("com.android.launcher3.popup.SystemShortcut", appInfoShortcutClass!!.name).forEach { className ->
            findClass(className, suppressError = true)
                .hookMethod("createAccessibilityAction")
                .suppressError()
                .runBefore { param ->
                    val action = param.thisObject.getExtraFieldSilently(ACTION_KEY) as? Action
                        ?: return@runBefore
                    val id = param.thisObject.getFieldSilently("mAccessibilityActionId") as? Int ?: return@runBefore
                    param.result = AccessibilityNodeInfo.AccessibilityAction(id, modRes.getString(action.labelRes))
                }
        }

        hookAppIconPopup()
        hookRecentsMenu()
    }

    private fun hookAppIconPopup() {
        val factoryClass = findClass(
            $$"com.android.launcher3.popup.SystemShortcut$Factory",
            suppressError = true
        ) ?: return

        listOf(Action.EDIT, Action.KILL, Action.UNINSTALL).forEach { action ->
            popupFactories[action] = Proxy.newProxyInstance(
                factoryClass.classLoader,
                arrayOf(factoryClass)
            ) { proxy, method, args ->
                when (method.name) {
                    "getShortcut" -> createShortcut(action, args.orEmpty())
                    "equals" -> proxy === args?.getOrNull(0)
                    "hashCode" -> System.identityHashCode(proxy)
                    "toString" -> "PixelLauncherEnhanced${action.name}ShortcutFactory"
                    else -> null
                }
            }
        }

        listOf(
            "com.google.android.apps.nexuslauncher.NexusLauncherActivity",
            "com.android.launcher3.uioverrides.QuickstepLauncher",
            "com.android.launcher3.Launcher"
        )
            .firstNotNullOfOrNull { className ->
                findClass(className, suppressError = true)
                    ?.takeIf { clazz -> clazz.declaredMethods.any { it.name == "getSupportedShortcuts" } }
            }
            .hookMethod("getSupportedShortcuts")
            .suppressError()
            .runAfter { param ->
                @Suppress("UNCHECKED_CAST")
                val original = param.result as? Stream<Any?> ?: return@runAfter
                val added = buildList {
                    if (popupEditApp) add(popupFactories[Action.EDIT])
                    if (popupKillApp) add(popupFactories[Action.KILL])
                    if (popupUninstallApp) add(popupFactories[Action.UNINSTALL])
                }.filterNotNull()

                if (added.isNotEmpty()) {
                    param.result = Stream.concat(original, added.stream())
                }
            }
    }

    private fun hookRecentsMenu() {
        findClass("com.android.quickstep.TaskOverlayFactory", suppressError = true)
            .hookMethod("getEnabledShortcuts")
            .suppressError()
            .runAfter { param ->
                if (!recentsKillApp && !recentsUninstallApp && !recentsLockApp) return@runAfter

                val original = param.result as? List<*> ?: return@runAfter
                val template = original.firstOrNull {
                    appInfoShortcutClass!!.isInstance(it) &&
                            it.getExtraFieldSilently(ACTION_KEY) == null
                } ?: return@runAfter
                val args = arrayOf(
                    template.getFieldSilently("mTarget"),
                    template.getFieldSilently("mItemInfo"),
                    template.getFieldSilently("mOriginalView")
                )
                val added = buildList {
                    if (recentsLockApp) add(createShortcut(lockAction(args), args))
                    if (recentsKillApp) add(createShortcut(Action.KILL, args))
                    if (recentsUninstallApp) add(createShortcut(Action.UNINSTALL, args))
                }.filterNotNull()

                if (added.isNotEmpty()) {
                    param.result = ArrayList(original).apply { addAll(added) }
                }
            }
    }

    private fun Array<out Any?>.itemInfo(): Any? = firstOrNull { arg ->
        arg != null && itemInfoClass?.isInstance(arg) ?: (arg.getFieldSilently("itemType") != null)
    }

    private fun lockAction(args: Array<out Any?>): Action {
        val itemInfo = args.itemInfo()
        val packageName = itemInfo.packageName() ?: return Action.LOCK
        val locked = LockedApps.isLocked(mContext, packageName, itemInfo.user().userId())
        return if (locked) Action.UNLOCK else Action.LOCK
    }

    private fun createShortcut(action: Action, args: Array<out Any?>): Any? {
        val constructor = appInfoShortcutConstructor ?: return null
        val itemInfo = args.itemInfo() ?: return null
        val packageName = itemInfo.packageName() ?: return null

        if (packageName == mContext.packageName) return null
        if (action == Action.EDIT && editTarget(itemInfo) == null) return null
        if (action == Action.UNINSTALL && !isUninstallable(packageName, itemInfo.user())) {
            return null
        }

        val constructorArgs = constructor.parameterTypes.map { type ->
            args.firstOrNull { type.isInstance(it) } ?: when (type) {
                Boolean::class.javaPrimitiveType -> false
                Int::class.javaPrimitiveType -> 0
                else -> null
            }
        }

        return runCatching {
            constructor.newInstance(*constructorArgs.toTypedArray()).apply {
                val labelId = InjectedResources.idFor(action.labelRes)
                setField("mIconResId", InjectedResources.idFor(action.iconRes))
                if (hasField("mLabelResId")) {
                    setField("mLabelResId", labelId)
                } else {
                    setField("mLabel", resourceString(labelId) ?: fixedString(modRes.getString(action.labelRes)))
                }
                setFieldSilently("mAccessibilityActionId", labelId)
                setFieldSilently("mIsCollapsible", true)
                this.setExtraField(ACTION_KEY, action)
            }
        }.onFailure {
            log(this@AppShortcuts, it)
        }.getOrNull()
    }

    private fun resourceString(resId: Int): Any? {
        return findClass($$"com.android.launcher3.popup.ui.StringContainer$ResourceString", suppressError = true)
            ?.getConstructor(Int::class.javaPrimitiveType)
            ?.newInstance(resId)
    }

    private fun fixedString(text: String): Any? {
        return findClass($$"com.android.launcher3.popup.ui.StringContainer$FixedString", suppressError = true)
            ?.getConstructor(String::class.java)
            ?.newInstance(text)
    }

    private fun Any.hasField(name: String): Boolean {
        var type: Class<*>? = javaClass
        while (type != null) {
            if (type.declaredFields.any { it.name == name }) return true
            type = type.superclass
        }
        return false
    }

    private fun performAction(action: Action, context: Context, itemInfo: Any?) {
        val packageName = itemInfo.packageName() ?: return
        val user = itemInfo.user()

        when (action) {
            Action.EDIT -> {
                val component = editTarget(itemInfo) ?: return
                val container = itemInfo.getFieldSilently("container") as? Int ?: -1
                val title = itemInfo.getFieldSilently("title") as? CharSequence

                runCatching {
                    context.startActivity(
                        Intent()
                            .setComponent(ComponentName(BuildConfig.APPLICATION_ID, EDITOR_ACTIVITY))
                            .putExtra(EXTRA_COMPONENT, component.flattenToString())
                            .putExtra(EXTRA_LABEL, title?.toString())
                            .putExtra(EXTRA_HOME, container >= 0 || container in HOME_CONTAINERS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }.onFailure {
                    log(this@AppShortcuts, it)
                }
            }

            Action.KILL -> {
                val userId = user.userId()
                enqueueProxyCommand { proxy ->
                    proxy.runCommand("am force-stop --user $userId $packageName")
                }

                val label = itemInfo.getFieldSilently("title") as? CharSequence ?: packageName
                Toast.makeText(
                    context,
                    modRes.getString(R.string.app_killed, label),
                    Toast.LENGTH_SHORT
                ).show()
            }

            Action.LOCK, Action.UNLOCK -> {
                val locked = action == Action.LOCK
                LockedApps.setLocked(context, packageName, user.userId(), locked)

                val label = itemInfo.getFieldSilently("title") as? CharSequence ?: packageName
                Toast.makeText(
                    context,
                    modRes.getString(if (locked) R.string.app_locked else R.string.app_unlocked, label),
                    Toast.LENGTH_SHORT
                ).show()
            }

            Action.UNINSTALL -> {
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_DELETE, Uri.fromParts("package", packageName, null))
                            .putExtra(Intent.EXTRA_USER, user)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }.onFailure {
                    log(this@AppShortcuts, it)
                }
            }
        }
    }

    /**
     * Ends Recents LiveTile cleanly before launching App Info from the Recents task menu.
     * Without ending the active RecentsAnimationController first, starting Settings triggers
     * RecentsTransitionHandler.merge -> AbsSwipeUpHandler.onInvalidTasksAppeared which finishes
     * back to the paused app or races with QuickstepTransitionManager's RemoteTransition.
     */
    private fun handleRecentsAppInfoClick(shortcut: Any, view: View): Boolean {
        // R8 merges AppInfo (c == 0) with Private Space Install/Uninstall in NexusLauncher.
        val r8ClassId = shortcut.getFieldSilently("c") as? Int ?: 0
        if (r8ClassId != 0) return false

        val target = shortcut.getFieldSilently("mTarget") ?: return false
        val itemInfo = shortcut.getFieldSilently("mItemInfo") ?: return false
        val originalView = shortcut.getFieldSilently("mOriginalView") as? View
        val itemType = itemInfo.getFieldSilently("itemType") as? Int
        val isRecentsTask = itemType == ITEM_TYPE_TASK
                || (originalView != null && originalView.javaClass.name.endsWith("TaskView"))
        if (!isRecentsTask) return false

        val componentName = (itemInfo.callMethodSilently("getTargetComponent") as? ComponentName)
            ?: (itemInfo.getFieldSilently("componentName") as? ComponentName)
            ?: return false
        val user = itemInfo.user()
        val ctx = view.context
        val loc = IntArray(2)
        view.getLocationOnScreen(loc)
        val sourceBounds = Rect(loc[0], loc[1], loc[0] + view.width, loc[1] + view.height)

        findClass("com.android.launcher3.AbstractFloatingView", suppressError = true)
            .callStaticMethodSilently("closeAllOpenViews", target)

        val launchDetails = Runnable {
            runCatching {
                ctx.getSystemService(LauncherApps::class.java)
                    .startAppDetailsActivity(
                        componentName,
                        user,
                        sourceBounds,
                        ActivityOptions.makeBasic().toBundle()
                    )
            }.onFailure {
                log(this@AppShortcuts, it)
            }
        }

        val recentsView = (originalView?.parent as? ViewGroup)
            ?.takeIf { it.javaClass.name.endsWith("RecentsView") }
            ?: (target.callMethodSilently("getOverviewPanel") as? ViewGroup)
        if (recentsView != null) {
            val finishAndLaunch = Runnable {
                runCatching {
                    recentsView.callMethod("finishRecentsAnimation", true, false, launchDetails)
                }.recoverCatching {
                    recentsView.callMethod("finishRecentsAnimation", true, launchDetails)
                }.onFailure {
                    launchDetails.run()
                }
            }
            runCatching {
                recentsView.callMethod("switchToScreenshot", finishAndLaunch)
            }.onFailure {
                finishAndLaunch.run()
            }
        } else {
            launchDetails.run()
        }
        return true
    }

    private fun dismissTaskView(taskView: View?) {
        val recentsView = taskView?.parent ?: return
        val recentsViewClass =
            findClass("com.android.quickstep.views.RecentsView", "com.android.quickstep.recents.views.RecentsView", suppressError = true) ?: return
        if (!recentsViewClass.isInstance(recentsView)) return

        runCatching { recentsView.callMethod("dismissTaskView", taskView, true) }
            .recoverCatching { recentsView.callMethod("dismissTaskView", taskView, true, true) }
            .recoverCatching { recentsView.callMethod("dismissTask", taskView, true, true) }
            .onFailure { log(this@AppShortcuts, it) }
    }

    private fun isUninstallable(packageName: String, user: UserHandle): Boolean {
        val appInfo = runCatching {
            mContext.getSystemService(LauncherApps::class.java)
                .getApplicationInfo(packageName, 0, user)
        }.getOrNull() ?: return false

        return appInfo.flags and ApplicationInfo.FLAG_SYSTEM == 0 ||
                appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0
    }

    private fun Any?.packageName(): String? {
        return (callMethodSilently("getTargetComponent") as? ComponentName)?.packageName
            ?: (getFieldSilently("componentName") as? ComponentName)?.packageName
            ?: (getFieldSilently("intent") as? Intent)?.let { it.component?.packageName ?: it.`package` }
    }

    private fun editTarget(itemInfo: Any?): ComponentName? {
        val packageName = itemInfo.packageName() ?: return null

        return when (itemInfo.getFieldSilently("itemType")) {
            ITEM_TYPE_APPLICATION -> itemInfo.callMethodSilently("getTargetComponent") as? ComponentName
            ITEM_TYPE_DEEP_SHORTCUT -> {
                val id = itemInfo.callMethodSilently("getDeepShortcutId") as? String
                    ?: (itemInfo.getFieldSilently("intent") as? Intent)?.getStringExtra(EXTRA_SHORTCUT_ID)
                    ?: return null
                IconPackManager.shortcutComponent(packageName, id)
            }

            else -> null
        }
    }

    private fun UserHandle.userId(): Int {
        return callMethodSilently("getIdentifier") as? Int ?: hashCode()
    }

    private fun Any?.user(): UserHandle {
        return getFieldSilently("user") as? UserHandle ?: Process.myUserHandle()
    }

    companion object {
        private const val ACTION_KEY = "plenhanced_app_shortcut_action"
        private const val EDITOR_ACTIVITY = "${BuildConfig.APPLICATION_ID}.ui.activities.AppEditorActivity"
        private const val EXTRA_COMPONENT = "component"
        private const val EXTRA_LABEL = "label"
        private const val EXTRA_HOME = "home"
        private const val EXTRA_SHORTCUT_ID = "shortcut_id"
        private const val ITEM_TYPE_APPLICATION = 0
        private const val ITEM_TYPE_TASK = 7
        private const val ITEM_TYPE_DEEP_SHORTCUT = 6
        private val HOME_CONTAINERS = setOf(-100, -101, -103)
    }
}
