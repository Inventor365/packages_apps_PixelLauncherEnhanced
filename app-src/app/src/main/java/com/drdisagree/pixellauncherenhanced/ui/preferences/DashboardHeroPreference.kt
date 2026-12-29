package com.drdisagree.pixellauncherenhanced.ui.preferences

import androidx.appcompat.R as AppCompatR
import android.content.Context
import android.content.res.ColorStateList
import android.util.AttributeSet
import android.view.View
import android.widget.ImageButton
import android.widget.TextView
import androidx.preference.Preference
import androidx.preference.PreferenceViewHolder
import com.drdisagree.pixellauncherenhanced.R
import com.drdisagree.pixellauncherenhanced.data.common.Constants.LAUNCHER3_PACKAGE
import com.drdisagree.pixellauncherenhanced.data.common.Constants.PIXEL_LAUNCHER_PACKAGE
import com.drdisagree.pixellauncherenhanced.data.common.Constants.XPOSED_HOOK_CHECK
import com.drdisagree.pixellauncherenhanced.data.config.RPrefs
import com.drdisagree.pixellauncherenhanced.ui.widgets.LauncherPreviewView
import com.drdisagree.pixellauncherenhanced.utils.AppUtils
import com.drdisagree.pixellauncherenhanced.utils.EnhancementsSwitch
import com.drdisagree.pixellauncherenhanced.utils.LauncherUtils.restartLauncher
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.R as MaterialR

class DashboardHeroPreference(context: Context, attrs: AttributeSet?) : Preference(context, attrs) {

    init {
        layoutResource = R.layout.preference_dashboard_hero
        isSelectable = false
    }

    /** The launcher is restarting after the switch was turned on. */
    var starting = false
        set(value) {
            field = value
            notifyChanged()
        }

    private enum class Status { OFF, STARTING, ACTIVE, INACTIVE }

    private fun status(): Status = when {
        !EnhancementsSwitch.isEnabled(context) -> Status.OFF
        RPrefs.getBoolean(XPOSED_HOOK_CHECK, false) -> Status.ACTIVE
        starting -> Status.STARTING
        else -> Status.INACTIVE
    }

    fun refresh() = notifyChanged()

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        val root = holder.itemView
        val status = status()
        val failed = status == Status.INACTIVE

        bindStatus(root, status)
        bindLauncher(root)
        bindSurface(root, status)

        root.findViewById<TextView>(R.id.status_detail).apply {
            visibility = if (failed || status == Status.OFF) View.VISIBLE else View.GONE
            setText(
                when {
                    status == Status.OFF -> R.string.dashboard_status_off_desc
                    HookCheckPreference.bootlooped -> R.string.xposed_module_bootlooped_desc
                    else -> R.string.xposed_module_disabled_desc
                }
            )
        }
        root.findViewById<MaterialButton>(R.id.restart_button).apply {
            visibility = if (status == Status.OFF) View.GONE else View.VISIBLE
            setOnClickListener { context.restartLauncher() }
        }
        root.findViewById<ImageButton>(R.id.status_info).apply {
            visibility = if (failed) View.VISIBLE else View.GONE
            imageTintList = ColorStateList.valueOf(MaterialColors.getColor(root, MaterialR.attr.colorOnErrorContainer))
            setOnClickListener { HookCheckPreference.showHelp(context) }
        }
        root.findViewById<LauncherPreviewView>(R.id.launcher_preview).refresh()
    }

    private fun bindStatus(root: View, status: Status) {
        root.findViewById<TextView>(R.id.status_text).apply {
            setText(
                when (status) {
                    Status.OFF -> R.string.dashboard_status_off
                    Status.STARTING -> R.string.dashboard_status_starting
                    Status.ACTIVE -> R.string.dashboard_status_active
                    Status.INACTIVE -> R.string.dashboard_status_inactive
                }
            )
            setTextColor(
                MaterialColors.getColor(
                    root,
                    when (status) {
                        Status.OFF -> MaterialR.attr.colorOnSurfaceVariant
                        Status.INACTIVE -> AppCompatR.attr.colorError
                        else -> AppCompatR.attr.colorPrimary
                    }
                )
            )
        }
    }

    private fun bindSurface(root: View, status: Status) {
        // Only a launcher that should run the hooks and does not is worth an alarm.
        val normal = status != Status.INACTIVE
        val surface = MaterialColors.getColor(
            root,
            if (normal) MaterialR.attr.colorSurfaceContainer else MaterialR.attr.colorErrorContainer
        )
        val content = MaterialColors.getColor(
            root,
            if (normal) MaterialR.attr.colorOnSurface else MaterialR.attr.colorOnErrorContainer
        )
        val secondary = MaterialColors.getColor(
            root,
            if (normal) MaterialR.attr.colorOnSurfaceVariant else MaterialR.attr.colorOnErrorContainer
        )

        root.findViewById<MaterialCardView>(R.id.hero_card).apply {
            setCardBackgroundColor(surface)
            if (normal) {
                setOnClickListener(null)
                isClickable = false
            } else {
                setOnClickListener { HookCheckPreference.showHelp(context) }
            }
        }
        root.findViewById<TextView>(R.id.launcher_name).setTextColor(content)
        root.findViewById<TextView>(R.id.launcher_version).setTextColor(content)
        root.findViewById<TextView>(R.id.status_detail).setTextColor(secondary)
        if (!normal) root.findViewById<TextView>(R.id.status_text).setTextColor(content)
        root.findViewById<LauncherPreviewView>(R.id.launcher_preview).alpha = if (status == Status.ACTIVE) 1f else INACTIVE_PREVIEW_ALPHA

        root.findViewById<MaterialButton>(R.id.restart_button).apply {
            if (getTag(R.id.restart_button) == null) {
                setTag(R.id.restart_button, listOf(backgroundTintList, textColors, iconTint))
            }
            @Suppress("UNCHECKED_CAST")
            val defaults = getTag(R.id.restart_button) as List<ColorStateList?>

            if (normal) {
                backgroundTintList = defaults[0]
                setTextColor(defaults[1])
                iconTint = defaults[2]
            } else {
                val onError = ColorStateList.valueOf(MaterialColors.getColor(root, MaterialR.attr.colorOnError))
                backgroundTintList = ColorStateList.valueOf(MaterialColors.getColor(root, AppCompatR.attr.colorError))
                setTextColor(onError)
                iconTint = onError
            }
        }
    }

    private fun bindLauncher(root: View) {
        val packageManager = context.packageManager
        val info = AppUtils.orderedLauncherPackages.firstNotNullOfOrNull { packageName ->
            runCatching { packageManager.getPackageInfo(packageName, 0) }.getOrNull()
        }


        root.findViewById<TextView>(R.id.launcher_name).text = info?.applicationInfo
            ?.loadLabel(packageManager)
            ?: context.getString(R.string.dashboard_launcher_missing)
        root.findViewById<TextView>(R.id.launcher_version).apply {
            visibility = if (info?.versionName != null) View.VISIBLE else View.GONE
            text = context.getString(R.string.dashboard_launcher_version, info?.versionName.orEmpty())
        }
    }

    companion object {
        private const val INACTIVE_PREVIEW_ALPHA = 0.45f
    }
}
