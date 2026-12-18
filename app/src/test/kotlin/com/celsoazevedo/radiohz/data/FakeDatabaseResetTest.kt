package com.celsoazevedo.radiohz.data

import com.celsoazevedo.radiohz.data.db.Rescued

class FakeDatabaseResetTest : DatabaseResetContract() {
    private val fake = FakeDatabaseReset()

    override val reset: DatabaseReset = fake

    override fun givenReset(rescued: Rescued) = fake.reset(rescued)
}
