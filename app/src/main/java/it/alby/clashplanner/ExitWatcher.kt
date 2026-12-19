package it.alby.clashplanner

import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.PowerManager
import android.os.Process
import android.provider.Settings

const val GAME = "com.supercell.clashofclans"

/** Segue le app in primo piano nell'ordine in cui si aprono. Tempi in millisecondi. */
class GameVisit(private val self: String) {
    /** Da quando il gioco è aperto; null se non lo è. */
    var since: Long? = null
        private set

    /** Restituisce l'inizio della visita quando si passa dal gioco a un'altra app. */
    fun opened(app: String, at: Long): Long? {
        if (app == GAME) {
            if (since == null) since = at
            return null
        }
        val visit = since
        since = null
        // Se si apre Clash Planner non serve nulla: legge gli appunti da sola.
        return if (app == self) null else visit
    }
}

/**
 * Quando esci dal gioco apre per un istante [ImportActivity], perché Android fa leggere gli appunti solo a chi è in primo piano.
 * Guarda soltanto quale app è aperta: nel gioco non legge e non tocca nulla.
 */
class ExitWatcher : Service() {
    private val thread = HandlerThread("exit-watcher")
    private lateinit var handler: Handler
    private lateinit var visit: GameVisit
    private var readUntil = 0L
    private val poll = Runnable { check(launch = true) }

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            handler.removeCallbacks(poll)
            if (intent.action == Intent.ACTION_SCREEN_ON) handler.post(poll) // a schermo spento non c'è nulla da controllare
        }
    }

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Importazione automatica", NotificationManager.IMPORTANCE_MIN))
        val open = PendingIntent.getActivity(this, 4, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        startForeground(
            1,
            Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_tile).setContentTitle("Importazione automatica attiva")
                .setContentIntent(open).setOngoing(true).build(),
        )
        visit = GameVisit(packageName)
        readUntil = System.currentTimeMillis() - 3_600_000
        thread.start()
        handler = Handler(thread.looper)
        registerReceiver(screen, IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) }, RECEIVER_NOT_EXPORTED)
        // La prima lettura ricostruisce solo se il gioco è già aperto: le uscite passate non contano.
        handler.post { check(launch = false) }
    }

    private fun check(launch: Boolean) {
        val now = System.currentTimeMillis()
        val events = getSystemService(UsageStatsManager::class.java).queryEvents(readUntil, now)
        val event = UsageEvents.Event()
        var left: Long? = null
        var last = readUntil
        while (events != null && events.getNextEvent(event)) {
            last = maxOf(last, event.timeStamp + 1)
            if (event.eventType == UsageEvents.Event.ACTIVITY_RESUMED) visit.opened(event.packageName, event.timeStamp)?.let { left = it }
        }
        // Riparte dall'ultimo evento letto e non da adesso: Android può registrarne uno con un attimo di ritardo.
        readUntil = last
        if (launch) left?.let { since ->
            startActivity(
                Intent(this, ImportActivity::class.java).putExtra(ImportActivity.SINCE, since)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
            )
        }
        handler.removeCallbacks(poll)
        // Serve prontezza solo mentre si gioca; altrimenti controlli radi per la batteria.
        if (getSystemService(PowerManager::class.java).isInteractive) handler.postDelayed(poll, if (visit.since != null) 1_000 else 5_000)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        unregisterReceiver(screen)
        thread.quitSafely()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "auto"
        private fun prefs(context: Context) = context.getSharedPreferences("state", Context.MODE_PRIVATE)

        fun enabled(context: Context) = prefs(context).getBoolean("auto", false)

        fun enable(context: Context, on: Boolean) {
            prefs(context).edit().putBoolean("auto", on).apply()
            sync(context)
        }

        fun canSeeApps(context: Context) = context.getSystemService(AppOpsManager::class.java)
            .unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED

        fun canOpen(context: Context) = Settings.canDrawOverlays(context)

        /** Allinea il servizio a interruttore e permessi. Android può rifiutare l'avvio dallo sfondo: si riprova alla prossima apertura. */
        fun sync(context: Context) {
            val service = Intent(context, ExitWatcher::class.java)
            if (enabled(context) && canSeeApps(context) && canOpen(context)) runCatching { context.startForegroundService(service) }
            else context.stopService(service)
        }
    }
}
