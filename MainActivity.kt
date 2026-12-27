package com.lorddelta.bot

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.chaquo.python.Python

class MainActivity : Activity() {
    // permissões do convite: View Channels + Send Messages + Embed Links + Attach Files + Read Message History
    private val invitePermissions = 117760

    private lateinit var tokenInput: EditText
    private lateinit var appIdInput: EditText
    private lateinit var statusView: TextView
    private lateinit var logView: TextView
    @Volatile private var polling = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (16 * resources.displayMetrics.density).toInt()

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        fun label(text: String) = TextView(this).apply { this.text = text; textSize = 14f }
        fun button(text: String, onClick: () -> Unit) = Button(this).apply {
            this.text = text
            setOnClickListener { onClick() }
        }

        column.addView(TextView(this).apply {
            text = "Lord Delta Executor"
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
        })

        column.addView(label("Token do bot"))
        tokenInput = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
        }
        column.addView(tokenInput)

        column.addView(label("ID da aplicação"))
        appIdInput = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
        }
        column.addView(appIdInput)

        column.addView(button("Ligar bot") { startBot() })
        column.addView(button("Desligar bot") { stopBot() })
        column.addView(button("Convidar bot para o servidor") { invite() })
        column.addView(button("Permitir rodar em segundo plano (bateria)") {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        })

        statusView = TextView(this).apply { text = "Status: parado"; textSize = 16f; setPadding(0, pad, 0, pad / 2) }
        column.addView(statusView)
        logView = TextView(this).apply {
            typeface = Typeface.MONOSPACE
            textSize = 11f
            setTextIsSelectable(true)
        }
        column.addView(logView)

        setContentView(ScrollView(this).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            addView(column)
        })

        tokenInput.setText(Config.token(this))
        appIdInput.setText(Config.appId(this))

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    private fun readInputs(): Pair<String, String>? {
        val token = tokenInput.text.toString().trim()
        val appId = appIdInput.text.toString().trim()
        if (token.isEmpty()) { toast("Preencha o token"); return null }
        if (!Regex("^\\d{17,20}$").matches(appId)) { toast("ID da aplicação inválido (17 a 20 números)"); return null }
        return Pair(token, appId)
    }

    private fun startBot() {
        val (token, appId) = readInputs() ?: return
        Config.save(this, token, appId)
        startForegroundService(Intent(this, BotService::class.java))
        toast("Ligando...")
    }

    private fun stopBot() {
        startService(Intent(this, BotService::class.java).setAction(BotService.ACTION_STOP))
    }

    private fun invite() {
        val appId = appIdInput.text.toString().trim()
        if (!Regex("^\\d{17,20}$").matches(appId)) { toast("Preencha o ID da aplicação primeiro"); return }
        val url = "https://discord.com/oauth2/authorize?client_id=$appId&scope=bot&permissions=$invitePermissions"
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    override fun onResume() {
        super.onResume()
        if (polling) return
        polling = true
        Thread {
            while (polling) {
                var status = "parado"
                var logs = ""
                try {
                    if (Python.isStarted()) {
                        val m = Python.getInstance().getModule("service_entry")
                        status = m.callAttr("status").toString()
                        logs = m.callAttr("logs").toString()
                    }
                } catch (e: Exception) {
                    status = "erro: ${e.message}"
                }
                runOnUiThread {
                    statusView.text = "Status: $status"
                    logView.text = logs
                }
                Thread.sleep(1000)
            }
        }.start()
    }

    override fun onPause() {
        polling = false
        super.onPause()
    }
}
