package dev.flipworks.game

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import dev.flipworks.BuildConfig
import dev.flipworks.sim.Ability
import dev.flipworks.sim.Autoplayer
import dev.flipworks.sim.Skill
import dev.flipworks.sim.Tier
import dev.flipworks.sim.Upgrade

/**
 * Debug-build commands for driving the game from adb while no one wears the headset:
 * `adb shell am broadcast -a dev.flipworks.DEBUG --es cmd "'BUY SODA'"`. Results go to logcat
 * under the Flipworks tag. The README lists the commands.
 */
object DebugBridge {
    const val ACTION = "dev.flipworks.DEBUG"

    fun register(context: Context): BroadcastReceiver? {
        if (!BuildConfig.DEBUG) return null
        val receiver =
            object : BroadcastReceiver() {
                override fun onReceive(c: Context, intent: Intent) {
                    val cmd = intent.getStringExtra("cmd") ?: return
                    ActiveSession.current?.debugCommand(cmd) ?: Log.w(GameSession.TAG, "debug: no session for $cmd")
                }
            }
        context.registerReceiver(receiver, IntentFilter(ACTION), Context.RECEIVER_EXPORTED)
        return receiver
    }

    /** Runs on the frame loop. */
    fun run(session: GameSession, line: String) {
        val parts = line.trim().split(Regex("\\s+"))
        val result =
            runCatching {
                    val shop = session.shop
                    val l = shop.ledger
                    when (parts[0].uppercase()) {
                        "TAP" -> session.press(parts[1].toFloat(), parts[2].toFloat(), hold = false)
                        "PRESS" -> session.press(parts[1].toFloat(), parts[2].toFloat(), hold = true)
                        "RELEASE" -> session.release()
                        "SWEEP" -> session.sweepAt(parts[1].toFloat(), parts[2].toFloat())
                        "BUY" -> check(shop.buyTier(Tier.valueOf(parts[1].uppercase()))) { "cannot buy" }
                        "BOT" -> repeat(parts.getOrNull(1)?.toInt() ?: 1) { check(shop.buyBot()) { "cannot hire" } }
                        "RECYCLER" -> check(shop.buyRecycler()) { "cannot buy recycler" }
                        "UPGRADE" -> check(shop.buyUpgrade(Upgrade.valueOf(parts[1].uppercase()))) { "cannot upgrade" }
                        "SKILL" -> check(shop.buySkill(Skill.valueOf(parts[1].uppercase()))) { "cannot learn" }
                        "UNLOCK" -> check(shop.unlockAbility(Ability.valueOf(parts[1].uppercase()))) { "cannot unlock" }
                        "CAST" -> check(shop.cast(Ability.valueOf(parts[1].uppercase()))) { "cannot cast" }
                        "REFILL" -> check(shop.refill(Ability.valueOf(parts[1].uppercase()))) { "cannot refill" }
                        "IPO" -> check(shop.goPublic()) { "not ready" }
                        "MONEY" -> l.money = parts[1].toDouble()
                        "CAPS" -> l.caps = parts[1].toDouble()
                        "EARNED" -> l.runEarned = parts[1].toDouble()
                        "TIMESCALE" -> session.timeScale = parts[1].toFloat().coerceIn(0f, 200f)
                        "AUTO" -> session.auto = if (parts.getOrNull(1)?.uppercase() == "OFF") null else Autoplayer(shop)
                        "OFFLINE" -> {
                            l.savedAt = java.lang.System.currentTimeMillis() - (parts[1].toDouble() * 1000).toLong()
                            Log.i(GameSession.TAG, "offline paid ${shop.payOffline(java.lang.System.currentTimeMillis())}")
                        }
                        "RESET" -> session.reset()
                        "LIGHT" -> session.lighting(parts[1].toFloat(), parts[2].toFloat(), parts.getOrNull(3)?.toFloat() ?: -55f, parts.getOrNull(4)?.toFloat() ?: 20f)
                        "RECENTER" -> session.recenter()
                        "SCREEN" -> session.show(Screen.valueOf(parts[1].uppercase()))
                        "START" -> session.start()
                        "RAISE" -> session.raiseTable(parts[1].toInt())
                        "STATE" -> Unit
                        else -> error("unknown command")
                    }
                }
                .exceptionOrNull()
        Log.i(GameSession.TAG, "debug '$line' ${result?.let { "failed: $it" } ?: "ok"} | ${session.debugState()}")
    }
}
