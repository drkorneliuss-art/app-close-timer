package com.shamil.apptimer

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.CheckBox
import androidx.appcompat.app.AppCompatActivity
import com.shamil.apptimer.databinding.ActivityExclusionsBinding

/** Простой список «Исключения»: отмеченные приложения таймер никогда не закрывает. */
class ExclusionsActivity : AppCompatActivity() {
    private data class Item(val pkg: String, val label: String)

    private lateinit var items: List<Item>
    private val checked = HashSet<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val b = ActivityExclusionsBinding.inflate(layoutInflater)
        setContentView(b.root)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        val pm = packageManager
        items = TargetFinder.launchable(this)
            .filter { it != packageName }
            .map { p ->
                val label = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() }.getOrDefault(p)
                Item(p, label)
            }
            .sortedBy { it.label.lowercase() }
        checked.addAll(Prefs.excluded(this))

        b.list.adapter = object : BaseAdapter() {
            override fun getCount() = items.size
            override fun getItem(position: Int) = items[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val cb = (convertView as? CheckBox) ?: layoutInflater.inflate(R.layout.item_app, parent, false) as CheckBox
                val it = items[position]
                cb.setOnCheckedChangeListener(null)
                cb.text = getString(R.string.app_row, it.label, it.pkg)
                cb.isChecked = it.pkg in checked
                cb.setOnCheckedChangeListener { _, on ->
                    if (on) checked.add(it.pkg) else checked.remove(it.pkg)
                    Prefs.setExcluded(this@ExclusionsActivity, checked)
                }
                return cb
            }
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}
