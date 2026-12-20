package com.litemail.app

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
import com.litemail.app.ui.MailAccountsScreen
import com.litemail.app.ui.MailHomeScreen
import com.litemail.app.ui.theme.LiteMailTheme
import com.litemail.app.ui.theme.LocalGlassTokens

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = application as LiteMailApp
        val mailVm = ViewModelProvider(this, app.createMailViewModelFactory())[MailViewModel::class.java]

        setContent {
            LiteMailTheme {
                val tokens = LocalGlassTokens.current
                var showAccounts by rememberSaveable { mutableStateOf(false) }

                BackHandler(enabled = showAccounts) {
                    showAccounts = false
                }

                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = tokens.backgroundColor
                ) {
                    if (showAccounts) {
                        MailAccountsScreen(
                            mailVm = mailVm,
                            onBack = { showAccounts = false }
                        )
                    } else {
                        MailHomeScreen(
                            mailVm = mailVm,
                            onOpenAccountsSettings = { showAccounts = true }
                        )
                    }
                }
            }
        }
    }
}
