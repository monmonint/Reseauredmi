package fr.reseauredmi.mode

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.result.ActivityResultLauncher
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import fr.reseauredmi.mode.databinding.ActivityMainBinding

/**
 * Section « Applis hors connexion » de l’écran principal.
 * L’état affiché est toujours relu sur le téléphone (pare-feu + netpolicy), jamais supposé.
 */
class OfflineSection(
    private val activity: AppCompatActivity,
    private val binding: ActivityMainBinding,
    private val picker: ActivityResultLauncher<Intent>,
    private val onNeedsSetup: () -> Unit,
    private val onDetails: (String) -> Unit,
) {
    private var snapshot: OfflineApps.Snapshot? = null
    private var busyPackage: String? = null
    private var busy = false
    private var message: String? = null

    fun bind() {
        binding.offlineForceStop.isChecked = Prefs.offlineForceStop(activity)
        binding.offlineForceStop.setOnCheckedChangeListener { _, checked -> Prefs.setOfflineForceStop(activity, checked) }
        binding.offlineAdd.setOnClickListener {
            val intent = Intent(activity, AppPickerActivity::class.java)
                .putExtra(AppPickerActivity.EXTRA_EXCLUDE, Prefs.offlineApps(activity).toTypedArray())
            picker.launch(intent)
        }
        binding.offlineRefresh.setOnClickListener { refresh() }
        binding.offlineReapply.setOnClickListener { reapplyLost() }
        if (!OfflineApps.supported()) {
            message = activity.getString(R.string.offline_unsupported)
            binding.offlineAdd.isEnabled = false
        }
        render()
    }

    fun onPicked(packageName: String?) {
        if (packageName.isNullOrBlank()) return
        val list = Prefs.offlineApps(activity)
        if (packageName !in list) Prefs.setOfflineApps(activity, list + packageName)
        render()
        refresh()
    }

    fun refresh() {
        if (busy || !OfflineApps.supported()) return
        val packages = Prefs.offlineApps(activity)
        if (packages.isEmpty()) {
            render()
            return
        }
        if (!Prefs.adbLoopbackReady(activity)) {
            snapshot = null
            message = activity.getString(R.string.offline_needs_adb)
            render()
            return
        }
        run(null, interactive = false) { OfflineApps.read(activity, packages) }
    }

    private fun toggle(packageName: String) {
        if (busy) return
        if (!OfflineApps.supported()) return
        val packages = Prefs.offlineApps(activity)
        val cut = snapshot?.kind(packageName) != AppNetState.Kind.CUT
        run(packageName) {
            val result = OfflineApps.setCut(activity, packageName, cut, Prefs.offlineForceStop(activity), packages)
            if (result is OfflineApps.Result.Done && result.error == null) {
                Prefs.setOfflineWanted(activity, packageName, cut)
            }
            result
        }
    }

    private fun reapplyLost() {
        if (busy) return
        val packages = Prefs.offlineApps(activity)
        val lost = lostPackages()
        if (lost.isEmpty()) return
        run(null) { OfflineApps.reapply(activity, lost, Prefs.offlineForceStop(activity), packages) }
    }

    private fun remove(packageName: String) {
        val label = AppIcons.label(activity.packageManager, packageName)
        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.offline_remove_title, label))
            .setMessage(R.string.offline_remove_body)
            .setNegativeButton(R.string.close, null)
            .setPositiveButton(R.string.offline_remove_action) { _, _ ->
                val rest = Prefs.offlineApps(activity) - packageName
                val restricted = snapshot?.kind(packageName).let { it == AppNetState.Kind.CUT || it == AppNetState.Kind.PARTIAL }
                if (restricted && Prefs.adbLoopbackReady(activity)) {
                    run(packageName) {
                        val result = OfflineApps.setCut(activity, packageName, false, false, rest)
                        Prefs.setOfflineWanted(activity, packageName, false)
                        Prefs.setOfflineApps(activity, rest)
                        result
                    }
                } else {
                    Prefs.setOfflineWanted(activity, packageName, false)
                    Prefs.setOfflineApps(activity, rest)
                    render()
                }
            }
            .show()
    }

    private fun run(packageName: String?, interactive: Boolean = true, work: () -> OfflineApps.Result) {
        busy = true
        busyPackage = packageName
        render()
        AppExecutors.io.execute {
            val result = work()
            activity.runOnUiThread {
                busy = false
                busyPackage = null
                when (result) {
                    is OfflineApps.Result.Done -> {
                        snapshot = result.snapshot
                        message = result.error ?: if (lostPackages().isNotEmpty()) {
                            activity.getString(R.string.offline_lost_some)
                        } else {
                            null
                        }
                        onDetails(result.snapshot.log)
                    }
                    is OfflineApps.Result.Offline -> {
                        snapshot = null
                        message = activity.getString(R.string.offline_needs_adb) + "\n" + result.message
                        if (interactive) onNeedsSetup()
                    }
                }
                render()
            }
        }
    }

    private fun lostPackages(): List<String> {
        val snap = snapshot ?: return emptyList()
        val wanted = Prefs.offlineWanted(activity)
        return Prefs.offlineApps(activity).filter { it in wanted && snap.kind(it) != AppNetState.Kind.CUT }
    }

    fun render() {
        val packages = Prefs.offlineApps(activity)
        val list = binding.offlineList
        list.removeAllViews()
        binding.offlineEmpty.isVisible = packages.isEmpty()
        val wanted = Prefs.offlineWanted(activity)
        val inflater = LayoutInflater.from(activity)
        val pm = activity.packageManager
        for (name in packages) {
            val card = inflater.inflate(R.layout.item_offline_app, list, false) as MaterialCardView
            card.findViewById<ImageView>(R.id.appIcon).setImageDrawable(AppIcons.load(pm, name))
            val label = AppIcons.label(pm, name)
            card.findViewById<TextView>(R.id.appName).text = label
            val kind = snapshot?.kind(name) ?: AppNetState.Kind.UNKNOWN
            val view = OfflineView.of(kind, wanted = name in wanted, busy = busyPackage == name)
            val state = card.findViewById<TextView>(R.id.appState)
            state.setText(view.text)
            val badge = card.findViewById<TextView>(R.id.appBadge)
            badge.text = view.badge
            badge.background = GradientDrawable().apply {
                cornerRadius = 40f * activity.resources.displayMetrics.density / 3f
                setColor(view.color)
            }
            card.contentDescription = label + ", " + activity.getString(view.text)
            card.isEnabled = !busy
            card.setOnClickListener { toggle(name) }
            card.setOnLongClickListener {
                remove(name)
                true
            }
            list.addView(card)
        }
        binding.offlineReapply.isVisible = !busy && lostPackages().isNotEmpty()
        binding.offlineRefresh.isEnabled = !busy && packages.isNotEmpty()
        binding.offlineStatus.isVisible = !message.isNullOrBlank()
        binding.offlineStatus.text = message
    }
}

/** Texte et couleur d’une ligne, séparés pour être testés. */
data class OfflineView(val text: Int, val badge: String, val color: Int) {
    companion object {
        private const val RED = 0xFFC62828.toInt()
        private const val GREEN = 0xFF2E7D32.toInt()
        private const val ORANGE = 0xFFEF6C00.toInt()
        private const val GREY = 0xFF757575.toInt()

        fun of(kind: AppNetState.Kind, wanted: Boolean, busy: Boolean): OfflineView = when {
            busy -> OfflineView(R.string.offline_state_busy, "…", GREY)
            kind == AppNetState.Kind.CUT -> OfflineView(R.string.offline_state_cut, "COUPÉ", RED)
            kind == AppNetState.Kind.UNKNOWN -> OfflineView(R.string.offline_state_unknown, "?", GREY)
            wanted -> OfflineView(R.string.offline_state_lost, "PERDU", ORANGE)
            kind == AppNetState.Kind.PARTIAL -> OfflineView(R.string.offline_state_partial, "PARTIEL", ORANGE)
            else -> OfflineView(R.string.offline_state_active, "ACTIF", GREEN)
        }
    }
}
