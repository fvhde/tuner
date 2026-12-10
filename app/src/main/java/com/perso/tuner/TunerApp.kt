package com.perso.tuner

import android.app.Application
import com.perso.tuner.data.Epg
import com.perso.tuner.data.Repo
import com.perso.tuner.player.TunerPlayer
import com.perso.tuner.ui.AppState
import kotlinx.coroutines.MainScope

/** Holds the few long-lived objects. They outlive the activity so leaving and coming back is instant. */
class TunerApp : Application() {
    val scope = MainScope()
    val repo by lazy { Repo(this) }
    val epg by lazy { Epg(repo, scope, cacheDir) }
    val player by lazy { TunerPlayer(this, repo.http, scope) }
    val football by lazy { com.perso.tuner.data.Football(repo, scope, cacheDir, epg.whole) }
    val updater by lazy { com.perso.tuner.data.Updater(this, repo.http) }
    val state by lazy { AppState(repo, epg, player, football, updater, scope) }
    var started = false
}
