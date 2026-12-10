package com.xtremwheel.euc

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.xtremwheel.euc.databinding.MainListViewBinding
import com.xtremwheel.euc.views.MainView
import com.xtremwheel.euc.trace.TraceView
import com.xtremwheel.euc.shared.WearPage
import com.xtremwheel.euc.shared.WearPages
import kotlin.collections.LinkedHashMap

class MainRecyclerAdapter(var pages: WearPages, private var wd: WearData): RecyclerView.Adapter<RecyclerView.ViewHolder>() {
    private var pagesView = LinkedHashMap<WearPage, RecyclerView.ViewHolder?>()
    private lateinit var mainView: MainView
    private var traceView: TraceView? = null

    /** Thème du compteur (couleurs, fond des arcs en fondu) ; null = thème d'origine. */
    var theme: com.xtremwheel.euc.shared.theme.ThemeSpec? = null
        set(value) {
            field = value
            if (::mainView.isInitialized) mainView.theme = value
            traceView?.theme = value
        }

    /** Style du compteur reçu du téléphone (0 rond, 1 digital, 2 double anneau, 3 LED). */
    var gaugeStyle: Int = 0
        set(value) {
            field = value
            if (::mainView.isInitialized) mainView.gaugeStyle = value
        }

    /** Écran Trace : demande d'autorisation et retour des gestes (gérés par l'activité). */
    var onTraceRequestPermission: (() -> Unit)? = null
    var onTraceFeedback: ((String) -> Unit)? = null

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        return if (viewType == TYPE_MAIN) {
            // create mainPage
            mainView = MainView(parent.context, null, wd).also { it.theme = theme; it.gaugeStyle = gaugeStyle }
            ViewHolder(mainView)
        } else if (viewType == TYPE_TRACE) {
            val view = TraceView(parent.context, wd).also {
                it.theme = theme
                it.onRequestPermission = { onTraceRequestPermission?.invoke() }
                it.onFeedback = { msg -> onTraceFeedback?.invoke(msg) }
            }
            traceView = view
            ViewHolder(view)
        } else {
            // other pages
            val inflater = LayoutInflater.from(parent.context)
            val itemBinding = MainListViewBinding.inflate(inflater, parent, false)
            ItemViewHolder(itemBinding)
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        pagesView[pages.elementAt(position)] = holder
        when (holder) {
            is ViewHolder -> {
                // main view
                holder.setIsRecyclable(false)
            }
            is ItemViewHolder -> {
                // other pages
                holder.bind(pages.elementAt(position))
            }
        }
    }

    override fun getItemCount(): Int {
        return pages.count()
    }

    // Type selon la page (et non selon la position : le compteur n'est pas forcément coché).
    override fun getItemViewType(position: Int): Int = when (pages.elementAt(position)) {
        WearPage.Main -> TYPE_MAIN
        WearPage.Trace -> TYPE_TRACE
        else -> TYPE_LIST
    }

    companion object {
        private const val TYPE_MAIN = 0
        private const val TYPE_TRACE = 1
        private const val TYPE_LIST = 2
    }

    fun updateScreen() {
        pagesView.forEach {
            if (it.key == WearPage.Main) {
                // Main screen
                if (::mainView.isInitialized) mainView.invalidate()
            } else if (it.key == WearPage.Trace) {
                traceView?.invalidate()
            } else {
                // other pages
                (it.value as? ItemViewHolder)?.update(wd)
            }
        }
    }

    class ViewHolder internal constructor(view: View) : RecyclerView.ViewHolder(view)

    class ItemViewHolder(private val itemBinding: MainListViewBinding) : RecyclerView.ViewHolder(itemBinding.root) {
        private lateinit var page: WearPage
        private lateinit var model: PageViewModel

        fun bind(page: WearPage) {
            this.page = page
            model = PageViewModel(itemBinding.root.context.getString(titleRes(page)))
            itemBinding.model = model
        }

        private fun titleRes(page: WearPage) = when (page) {
            WearPage.PWM -> R.string.page_pwm
            WearPage.Temperature -> R.string.page_temperature
            WearPage.Current -> R.string.page_current
            WearPage.Voltage -> R.string.page_voltage
            WearPage.Power -> R.string.page_power
            else -> R.string.page_distance
        }

        fun update(wd: WearData) {
            model.apply {
                when (page) {
                    WearPage.Current -> {
                        value.set(wd.current.toString())
                        min.set(wd.current.minString())
                        max.set(wd.current.maxString())
                    }
                    WearPage.Voltage -> {
                        value.set(wd.voltage.toString())
                        min.set(wd.voltage.minString())
                        max.set(wd.voltage.maxString())
                    }
                    WearPage.Power -> {
                        value.set(wd.power.toString())
                        min.set(wd.power.minString())
                        max.set(wd.power.maxString())
                    }
                    WearPage.PWM -> {
                        value.set(wd.pwm.toString())
                        minTitle.set("")
                        min.set("")
                        max.set(wd.pwm.maxString())
                    }
                    WearPage.Temperature -> {
                        value.set("${wd.temperature}℃")
                        min.set("${wd.temperature.minString()}℃")
                        max.set("${wd.temperature.maxString()}℃")
                    }
                    WearPage.Distance -> {
                        value.set(wd.distance.toString())
                        minTitle.set("")
                        min.set("")
                        maxTitle.set("")
                        max.set("")
                    }
                    else -> {
                    }
                }
            }
        }
    }
}
