package fr.reseauredmi.mode

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import fr.reseauredmi.mode.databinding.ActivityAppPickerBinding
import java.text.Normalizer

/** Liste des applis installées (icône, nom, recherche). Renvoie le paquet choisi. */
class AppPickerActivity : AppCompatActivity() {
    private lateinit var binding: ActivityAppPickerBinding
    private var all: List<Entry> = emptyList()
    private val adapter = Adapter { entry ->
        setResult(RESULT_OK, Intent().putExtra(EXTRA_PACKAGE, entry.packageName))
        finish()
    }

    data class Entry(val packageName: String, val label: String, val key: String)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityAppPickerBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        binding.pickerList.layoutManager = LinearLayoutManager(this)
        binding.pickerList.adapter = adapter
        binding.pickerSearch.doAfterTextChanged { filter(it?.toString().orEmpty()) }

        val exclude = intent.getStringArrayExtra(EXTRA_EXCLUDE).orEmpty().toSet() + packageName
        AppExecutors.io.execute {
            val entries = load(exclude)
            runOnUiThread {
                all = entries
                filter(binding.pickerSearch.text?.toString().orEmpty())
            }
        }
    }

    private fun load(exclude: Set<String>): List<Entry> {
        val pm = packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val resolved = pm.queryIntentActivities(launcher, 0)
        return resolved
            .asSequence()
            .map { it.activityInfo.applicationInfo }
            .distinctBy { it.packageName }
            .filter { it.packageName !in exclude && FirewallCommands.eligibleUid(it.uid) }
            .map { info ->
                val label = info.loadLabel(pm).toString()
                Entry(info.packageName, label, AppSearch.key(label + " " + info.packageName))
            }
            .sortedBy { AppSearch.key(it.label) }
            .toList()
    }

    private fun filter(query: String) {
        val shown = AppSearch.filter(all, query) { it.key }
        adapter.submit(shown)
        binding.pickerInfo.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
        binding.pickerInfo.setText(if (all.isEmpty()) R.string.picker_loading else R.string.picker_none)
    }

    private class Adapter(private val onPick: (Entry) -> Unit) : RecyclerView.Adapter<Holder>() {
        private var items: List<Entry> = emptyList()

        fun submit(next: List<Entry>) {
            items = next
            @Suppress("NotifyDataSetChanged")
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
            Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_pick_app, parent, false))

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val entry = items[position]
            holder.name.text = entry.label
            holder.pkg.text = entry.packageName
            holder.icon.setImageDrawable(AppIcons.load(holder.itemView.context.packageManager, entry.packageName))
            holder.itemView.setOnClickListener { onPick(entry) }
        }
    }

    private class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val icon: ImageView = view.findViewById(R.id.pickIcon)
        val name: TextView = view.findViewById(R.id.pickName)
        val pkg: TextView = view.findViewById(R.id.pickPackage)
    }

    companion object {
        const val EXTRA_PACKAGE = "package"
        const val EXTRA_EXCLUDE = "exclude"
    }
}

/** Recherche insensible à la casse et aux accents. */
object AppSearch {
    fun key(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase()

    fun <T> filter(items: List<T>, query: String, keyOf: (T) -> String): List<T> {
        val words = key(query).split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return items
        return items.filter { item -> val k = keyOf(item); words.all { k.contains(it) } }
    }
}

object AppIcons {
    private val cache = HashMap<String, Drawable?>()

    fun load(pm: PackageManager, packageName: String): Drawable? = synchronized(cache) {
        cache.getOrPut(packageName) {
            try {
                pm.getApplicationIcon(packageName)
            } catch (_: PackageManager.NameNotFoundException) {
                null
            }
        }
    }

    fun label(pm: PackageManager, packageName: String): String = try {
        @Suppress("DEPRECATION")
        pm.getApplicationInfo(packageName, 0).loadLabel(pm).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        packageName
    }
}
