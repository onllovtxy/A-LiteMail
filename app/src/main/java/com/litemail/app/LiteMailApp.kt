package com.litemail.app

import android.app.Application
import com.litemail.app.mail.MailAccountStore
import com.litemail.app.mail.MailDatabase
import com.litemail.app.mail.MailProtocolClient
import com.litemail.app.mail.MailRepository
import com.litemail.app.mail.MailViewModel
import com.litemail.app.mail.OutlookOAuthClient
import com.litemail.app.mail.OutlookOAuthSettings

class LiteMailApp : Application() {
    val accountStore: MailAccountStore by lazy { MailAccountStore(this) }
    val database: MailDatabase by lazy { MailDatabase(this) }
    val protocolClient: MailProtocolClient by lazy { MailProtocolClient() }
    val oauthClient: OutlookOAuthClient by lazy {
        OutlookOAuthClient(clientIdProvider = { OutlookOAuthSettings.clientId(this) })
    }
    val mailRepository: MailRepository by lazy {
        MailRepository(
            accountStore = accountStore,
            database = database,
            protocol = protocolClient,
            oauthClient = oauthClient
        )
    }

    fun createMailViewModelFactory() = MailViewModel.factory(
        repo = mailRepository,
        oauthClient = oauthClient,
        appContext = this
    )
}
