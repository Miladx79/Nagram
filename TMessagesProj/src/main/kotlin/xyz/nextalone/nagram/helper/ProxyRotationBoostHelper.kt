package xyz.nextalone.nagram.helper

import android.os.SystemClock
import org.telegram.messenger.AndroidUtilities
import org.telegram.messenger.MessagesController
import org.telegram.messenger.NotificationCenter
import org.telegram.messenger.ProxyRotationController
import org.telegram.messenger.SharedConfig
import org.telegram.messenger.UserConfig
import org.telegram.tgnet.ConnectionsManager
import xyz.nextalone.nagram.NaConfig

/**
 * More aggressive proxy auto switch. While the app is stuck connecting through a proxy, every rotation timeout it
 * moves on: to the fastest proxy known to work, else simply to the next one in the list that has not failed, and it
 * keeps doing so (checking the list in the background) until a connection is made. The stock auto switch only
 * switches once a check finds a working proxy.
 *
 * Takes over the notifications of [ProxyRotationController] while on; works only with auto switch enabled.
 */
object ProxyRotationBoostHelper {
    private const val CHECK_COOLDOWN = 2 * 60 * 1000L

    private var checking = false
    private var checkingStartedAt = 0L
    private val tick = Runnable { rotationTick() }

    @JvmStatic
    fun isEnabled(): Boolean = NaConfig.proxyAggressiveRotation.Bool()

    /** A notification for the rotation controller; true when handled here. */
    @JvmStatic
    fun handle(id: Int, account: Int): Boolean {
        if (!isEnabled()) return false
        when (id) {
            NotificationCenter.proxyCheckDone -> {
                if (!checking || !isActive() || !isConnecting()) return true
                if (switchToAvailable() || SharedConfig.proxyList.none { it.checking }) checking = false
            }
            NotificationCenter.proxySettingsChanged -> scheduleTick()
            NotificationCenter.didUpdateConnectionState -> {
                if (account != UserConfig.selectedAccount) return true
                if (isConnecting()) {
                    scheduleTick()
                } else {
                    checking = false
                    AndroidUtilities.cancelRunOnUIThread(tick)
                }
            }
        }
        return true
    }

    /** The setting changed: hand over between this and the stock rotation. */
    @JvmStatic
    fun onToggle() {
        AndroidUtilities.cancelRunOnUIThread(tick)
        checking = false
        ProxyRotationController.resetForModeChange()
        if (isEnabled() && isConnecting()) scheduleTick()
    }

    private fun isActive(): Boolean =
        SharedConfig.proxyRotationEnabled && SharedConfig.proxyList.size > 1 && SharedConfig.isProxyEnabled()

    private fun isConnecting(): Boolean =
        ConnectionsManager.getInstance(UserConfig.selectedAccount).connectionState == ConnectionsManager.ConnectionStateConnectingToProxy

    private fun timeoutMillis(): Long {
        val timeouts = ProxyRotationController.ROTATION_TIMEOUTS
        val index = SharedConfig.proxyRotationTimeout.takeIf { it in timeouts.indices } ?: ProxyRotationController.DEFAULT_TIMEOUT_INDEX
        return timeouts[index] * 1000L
    }

    private fun scheduleTick() {
        AndroidUtilities.cancelRunOnUIThread(tick)
        if (isActive()) AndroidUtilities.runOnUIThread(tick, timeoutMillis())
    }

    private fun rotationTick() {
        if (!isEnabled() || !isActive() || !isConnecting()) {
            checking = false
            return
        }
        // a check that never answered must not block the next round
        if (checking && SystemClock.elapsedRealtime() - checkingStartedAt > maxOf(timeoutMillis() * 3, 15000L)) {
            checking = false
            for (info in SharedConfig.proxyList) info.checking = false
        }
        val switched = switchToAvailable()
        startChecks()
        if (!switched) switchToNext()
        scheduleTick()
    }

    private fun startChecks() {
        val now = SystemClock.elapsedRealtime()
        val connections = ConnectionsManager.getInstance(UserConfig.selectedAccount)
        for (info in SharedConfig.proxyList) {
            if (info.checking || info.availableCheckTime != 0L && now - info.availableCheckTime < CHECK_COOLDOWN) continue
            if (!checking) {
                checking = true
                checkingStartedAt = now
            }
            info.checking = true
            connections.checkProxy(info.settings) { time ->
                AndroidUtilities.runOnUIThread {
                    info.availableCheckTime = SystemClock.elapsedRealtime()
                    info.checking = false
                    if (time == -1L) {
                        info.available = false
                        info.ping = 0
                    } else {
                        info.ping = time
                        info.available = true
                    }
                    NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.proxyCheckDone, info)
                }
            }
        }
    }

    private fun isFailed(info: SharedConfig.ProxyInfo): Boolean =
        !info.checking && info.availableCheckTime != 0L && !info.available

    private fun switchToAvailable(): Boolean {
        val best = SharedConfig.proxyList
            .filter { it !== SharedConfig.currentProxy && !it.checking && it.available }
            .minByOrNull { it.ping } ?: return false
        switchTo(best)
        return true
    }

    private fun switchToNext() {
        val list = ArrayList(SharedConfig.proxyList)
        val count = list.size
        if (count == 0) return
        val start = list.indexOf(SharedConfig.currentProxy)
        var fallback: SharedConfig.ProxyInfo? = null
        for (a in 1..count) {
            val info = list[Math.floorMod(start + a, count)]
            if (info === SharedConfig.currentProxy) continue
            if (fallback == null) fallback = info
            if (isFailed(info)) continue
            switchTo(info)
            return
        }
        fallback?.let(::switchTo)
    }

    private fun switchTo(info: SharedConfig.ProxyInfo) {
        val editor = MessagesController.getGlobalMainSettings().edit()
        editor.putBoolean("proxy_enabled", true)
        info.settings.toSharedPreferences(editor)
        editor.apply()
        SharedConfig.currentProxy = info
        ConnectionsManager.setProxySettings(true, info.settings)
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.proxySettingsChanged)
        NotificationCenter.getGlobalInstance().postNotificationName(NotificationCenter.proxyChangedByRotation)
    }
}
