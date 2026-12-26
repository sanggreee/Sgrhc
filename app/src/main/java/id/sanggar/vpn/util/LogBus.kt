package id.sanggar.vpn.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

object LogBus {
    private val listeners = CopyOnWriteArrayList<(String) -> Unit>()
    private val history = CopyOnWriteArrayList<String>()
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun log(msg: String) {
        val entry = "[${fmt.format(Date())}] $msg"
        history.add(entry)
        if (history.size > 500) history.removeAt(0)
        listeners.forEach { it(entry) }
    }

    fun snapshot(): List<String> = history.toList()

    fun clear() {
        history.clear()
        listeners.forEach { it("--- Logs cleared ---") }
    }

    fun subscribe(listener: (String) -> Unit) {
        listeners.add(listener)
    }

    fun unsubscribe(listener: (String) -> Unit) {
        listeners.remove(listener)
    }
}
