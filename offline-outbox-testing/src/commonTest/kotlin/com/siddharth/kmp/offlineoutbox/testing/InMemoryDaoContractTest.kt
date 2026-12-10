package com.siddharth.kmp.offlineoutbox.testing

import com.siddharth.kmp.offlineoutbox.OpOutboxDao
import com.siddharth.kmp.offlineoutbox.SubmitDraftDao

class InMemoryOpOutboxDaoContractTest : OpOutboxDaoContract() {
    override fun newDao(): OpOutboxDao = InMemoryOpOutboxDao()
}

class InMemorySubmitDraftDaoContractTest : SubmitDraftDaoContract() {
    override fun newDao(): SubmitDraftDao = InMemorySubmitDraftDao()
}
