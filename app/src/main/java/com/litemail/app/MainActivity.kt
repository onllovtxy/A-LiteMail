package com.litemail.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModelProvider
import com.litemail.app.mail.MailViewModel
import com.litemail.app.mail.OutlookOAuthCallback
import com.litemail.app.ui.MailAccountsScreen
import com.litemail.app.ui.MailHomeScreen
import com.litemail.app.ui.SettingsScreen
import com.litemail.app.ui.theme.LiteMailTheme
import com.litemail.app.ui.theme.LocalGlassTokens

private enum class AppScreen {
    Home,
    Settings,
    Accounts
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleOAuthIntent(intent)
        val app = application as LiteMailApp
        val mailVm = ViewModelProvider(this, app.createMailViewModelFactory())[MailViewModel::class.java]

        setContent {
            LiteMailTheme {
                val tokens = LocalGlassTokens.current
                var screen by rememberSaveable { mutableStateOf(AppScreen.Home) }
                var accountsReturnTo by rememberSaveable { mutableStateOf(AppScreen.Settings) }

                BackHandler(enabled = screen != AppScreen.Home) {
                    screen = if (screen == AppScreen.Accounts) accountsReturnTo else AppScreen.Home
                }

                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = tokens.backgroundColor
                ) {
                    when (screen) {
                        AppScreen.Home -> MailHomeScreen(
                            mailVm = mailVm,
                            onOpenSettings = { screen = AppScreen.Settings },
                            onOpenAccounts = {
                                accountsReturnTo = AppScreen.Home
                                screen = AppScreen.Accounts
                            }
                        )
                        AppScreen.Settings -> SettingsScreen(
                            mailVm = mailVm,
                            onBack = { screen = AppScreen.Home },
                            onOpenAccounts = {
                                accountsReturnTo = AppScreen.Settings
                                screen = AppScreen.Accounts
                            }
                        )
                        AppScreen.Accounts -> MailAccountsScreen(
                            mailVm = mailVm,
                            onBack = { screen = accountsReturnTo }
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOAuthIntent(intent)
    }

    private fun handleOAuthIntent(intent: Intent?) {
        val uri = intent?.data ?: return
        if (OutlookOAuthCallback.dispatch(uri)) {
            intent.data = null
        }
    }
}
