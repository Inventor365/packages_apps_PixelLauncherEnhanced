package com.drdisagree.pixellauncherenhanced.ui.preferences

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.widget.TextView
import androidx.preference.Preference
import androidx.preference.PreferenceViewHolder
import com.drdisagree.pixellauncherenhanced.PLEnhanced.Companion.appContext
import com.drdisagree.pixellauncherenhanced.R
import com.drdisagree.pixellauncherenhanced.data.common.Constants.ACTION_HOOK_CHECK_REQUEST
import com.drdisagree.pixellauncherenhanced.data.common.Constants.ACTION_HOOK_CHECK_RESULT
import com.drdisagree.pixellauncherenhanced.data.common.Constants.XPOSED_HOOK_CHECK
import com.drdisagree.pixellauncherenhanced.data.config.RPrefs
import com.drdisagree.pixellauncherenhanced.utils.AppUtils
import com.drdisagree.pixellauncherenhanced.utils.ExpressiveDialog
import com.drdisagree.pixellauncherenhanced.utils.LauncherUtils.restartLauncher
import com.drdisagree.pixellauncherenhanced.xposed.utils.BootLoopProtector.PACKAGE_STRIKE_KEY_KEY
import com.google.android.material.button.MaterialButton
import java.lang.ref.WeakReference

class HookCheckPreference(context: Context, attrs: AttributeSet?) : Preference(context, attrs) {

    private val handler = Handler(Looper.getMainLooper())
    private val delayedHandler = Handler(Looper.getMainLooper())
    private var isHookSuccessful = false
    private var receiverRegistered = false
    private var holderRef: WeakReference<PreferenceViewHolder>? = null
    private var hookPackages = context.resources.getStringArray(R.array.module_scope)
    private val intentFilterHooked = IntentFilter().apply {
        addAction(ACTION_HOOK_CHECK_RESULT)
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        holderRef = WeakReference(holder)
        updateUI()
    }

    private fun updateUI() {
        holderRef?.get()?.itemView?.let { itemView ->
            val pixelSelected = AppUtils.isPixelLauncherSelected
            val titleView = itemView.findViewById<TextView>(R.id.title)
            val summaryView = itemView.findViewById<TextView>(R.id.summary)
            val actionBtn = itemView.findViewById<MaterialButton>(R.id.btn_more)

            when {
                !pixelSelected -> {
                    titleView.setText(R.string.pixel_launcher_required_title)
                    summaryView.setText(R.string.pixel_launcher_not_selected_status)
                    actionBtn.setText(R.string.open_launcher_settings)
                }
                hasBootlooped -> {
                    titleView.setText(R.string.xposed_module_bootlooped_title)
                    summaryView.setText(R.string.xposed_module_bootlooped_desc)
                    actionBtn.setText(R.string.force_close_launcher)
                }
                else -> {
                    titleView.setText(R.string.xposed_module_disabled_title)
                    summaryView.setText(R.string.xposed_module_disabled_desc)
                    actionBtn.setText(R.string.more)
                }
            }

            itemView.setOnClickListener {
                if (!AppUtils.isPixelLauncherSelected) {
                    AppUtils.openLauncherSettings(context)
                } else {
                    showHelp(context)
                }
            }

            actionBtn.setOnClickListener {
                if (!AppUtils.isPixelLauncherSelected) {
                    AppUtils.openLauncherSettings(context)
                } else if (hasBootlooped) {
                    context.restartLauncher()
                } else {
                    showHelp(context)
                }
            }
        }
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    fun initializeHookCheck() {
        handler.removeCallbacks(hookCheckSender)
        delayedHandler.removeCallbacks(delayedHookCheck)

        if (!AppUtils.isPixelLauncherSelected) {
            isHookSuccessful = false
            isHooked = false
            hasBootlooped = false
            RPrefs.putBoolean(XPOSED_HOOK_CHECK, false)
            notifyChanged()
            return
        }

        delayedHandler.postDelayed(delayedHookCheck, 1000)

        if (!receiverRegistered) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(
                    hookCheckReceiver,
                    intentFilterHooked,
                    Context.RECEIVER_EXPORTED
                )
            } else {
                context.registerReceiver(
                    hookCheckReceiver,
                    intentFilterHooked
                )
            }
            receiverRegistered = true
        }

        isHookSuccessful = false
        handler.post(hookCheckSender)
    }

    private val delayedHookCheck: Runnable = Runnable {
        if (!isHooked) {
            hasBootlooped = false
            for (packageName in hookPackages) {
                val strikeKey = "$PACKAGE_STRIKE_KEY_KEY$packageName"

                if (RPrefs.getInt(strikeKey, 0) >= 3) {
                    hasBootlooped = true
                    break
                }
            }

            RPrefs.putBoolean(XPOSED_HOOK_CHECK, false)

            notifyChanged()
        }
    }

    private val hookCheckSender: Runnable = object : Runnable {
        override fun run() {
            if (!isHookSuccessful && AppUtils.isPixelLauncherSelected) {
                try {
                    context.sendBroadcast(Intent().setAction(ACTION_HOOK_CHECK_REQUEST))
                } catch (_: Exception) {
                }

                handler.postDelayed(this, 1000)
            }
        }
    }

    private val hookCheckReceiver: BroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == ACTION_HOOK_CHECK_RESULT) {
                isHookSuccessful = true

                try {
                    handler.removeCallbacks(hookCheckSender)
                    delayedHandler.removeCallbacks(delayedHookCheck)
                } catch (_: Exception) {
                }

                isHooked = true

                RPrefs.putBoolean(XPOSED_HOOK_CHECK, true)
            }
        }
    }

    override fun onDetached() {
        super.onDetached()

        try {
            handler.removeCallbacks(hookCheckSender)
            delayedHandler.removeCallbacks(delayedHookCheck)
            if (receiverRegistered) {
                context.unregisterReceiver(hookCheckReceiver)
                receiverRegistered = false
            }
        } catch (_: Exception) {
        }
    }

    companion object {
        private var hasBootlooped: Boolean = false
        var isHooked: Boolean = false

        val bootlooped: Boolean
            get() = hasBootlooped

        fun showHelp(context: Context) {
            if (!AppUtils.isPixelLauncherSelected) {
                ExpressiveDialog.show(
                    context = context,
                    icon = R.drawable.ic_info,
                    title = context.getString(R.string.pixel_launcher_required_title),
                    message = context.getString(R.string.pixel_launcher_required_desc),
                    positive = ExpressiveDialog.Action(context.getString(R.string.open_launcher_settings)) {
                        AppUtils.openLauncherSettings(context)
                    },
                    negative = ExpressiveDialog.Action(context.getString(R.string.understood)),
                    tone = ExpressiveDialog.Tone.ERROR
                )
                return
            }

            ExpressiveDialog.show(
                context = context,
                icon = if (hasBootlooped) R.drawable.ic_error else R.drawable.ic_info,
                title = context.getString(R.string.attention),
                message = if (!hasBootlooped) {
                    appContext.getString(R.string.lsposed_warn)
                } else {
                    context.getString(R.string.lsposed_bootloop_warn)
                },
                positive = ExpressiveDialog.Action(context.getString(R.string.force_close_launcher)) {
                    context.restartLauncher()
                },
                negative = ExpressiveDialog.Action(context.getString(R.string.understood)),
                tone = if (hasBootlooped) ExpressiveDialog.Tone.ERROR else ExpressiveDialog.Tone.PRIMARY
            )
        }
    }
}
