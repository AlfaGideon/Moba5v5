package com.moba5v5.coach

import android.app.Application
import com.moba5v5.coach.data.AccountClient
import com.moba5v5.coach.data.DataRepository
import com.moba5v5.coach.data.PoolEntry

class CoachApp : Application() {
    lateinit var repo: DataRepository
    lateinit var account: AccountClient
    var pool: List<PoolEntry> = emptyList()

    override fun onCreate() {
        super.onCreate()
        repo = DataRepository(this)
        repo.loadLocal()
        account = AccountClient(this)
    }
}
