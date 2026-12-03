package com.moba5v5.coach

import android.app.Application
import android.content.Context
import com.moba5v5.coach.data.AccountClient
import com.moba5v5.coach.data.DataRepository
import com.moba5v5.coach.data.PoolEntry

class CoachApp : Application() {
    lateinit var repo: DataRepository
    lateinit var account: AccountClient
    var pool: List<PoolEntry> = emptyList()

    // Купленные в текущем матче предметы (исключаются из рекомендаций сборки).
    private val matchPrefs by lazy { getSharedPreferences("coach_match", Context.MODE_PRIVATE) }
    var bought: Set<String>
        get() = matchPrefs.getString("bought", "")!!.split(",").filter { it.isNotEmpty() }.toSet()
        set(v) { matchPrefs.edit().putString("bought", v.joinToString(",")).apply() }

    fun toggleBought(id: String): Set<String> {
        val s = bought.toMutableSet()
        if (!s.add(id)) s.remove(id)
        bought = s
        return s
    }
    fun clearBought() { bought = emptySet() }

    override fun onCreate() {
        super.onCreate()
        repo = DataRepository(this)
        repo.loadLocal()
        account = AccountClient(this)
    }
}
