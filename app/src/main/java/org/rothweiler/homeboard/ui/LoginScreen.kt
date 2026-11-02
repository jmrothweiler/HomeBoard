package org.rothweiler.homeboard.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.rothweiler.homeboard.data.LoginFlow
import org.rothweiler.homeboard.data.Repo

@Composable
fun LoginScreen(vm: HomeViewModel) {
    val ctx = LocalContext.current
    var server by remember { mutableStateOf(Repo.prefs.server ?: "") }
    var manual by remember { mutableStateOf(false) }
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(top = 40.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("HomeBoard", style = MaterialTheme.typography.displaySmall)
            Text("Your household calendar, to-dos, groceries and medication reminders — kept in your Nextcloud.",
                color = HB.muted, fontSize = 18.sp)
            OutlinedTextField(server, { server = it; vm.loginError = null }, label = { Text("Nextcloud address") },
                placeholder = { Text("cloud.example.com") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())

            val busy = vm.loginBusy
            if (!manual) {
                PrimaryButton("Sign in with Nextcloud", Modifier.fillMaxWidth(), enabled = server.isNotBlank() && busy == null) {
                    vm.browserLogin(server) { url ->
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
                TextButton(onClick = { manual = true }) { Text("Use an app password instead", color = HB.accent) }
            } else {
                OutlinedTextField(user, { user = it }, label = { Text("User name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(password, { password = it }, label = { Text("App password") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
                Text("Create one in Nextcloud: Personal settings → Security → Devices & sessions → Create new app password.",
                    color = HB.faint, fontSize = 14.sp)
                PrimaryButton("Sign in", Modifier.fillMaxWidth(), enabled = server.isNotBlank() && user.isNotBlank() && password.isNotBlank() && busy == null) {
                    vm.manualLogin(server, user, password)
                }
                TextButton(onClick = { manual = false }) { Text("Sign in with the browser instead", color = HB.accent) }
            }

            busy?.let {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    CircularProgressIndicator(color = HB.accent)
                    Text(it, color = HB.muted, modifier = Modifier.padding(top = 10.dp))
                    TextButton(onClick = { vm.cancelLogin() }) { Text("Cancel") }
                }
            }
            vm.loginError?.let { Text(it, color = HB.bad, fontSize = 16.sp) }
        }
    }
}
