package com.anton.voicetombola // <-- Lascia il package originale del tuo file

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import androidx.appcompat.app.AppCompatActivity
import androidx.core.net.toUri

class InfoActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_info)

        val btnApriGithub = findViewById<Button>(R.id.btnApriGithub)
        btnApriGithub.setOnClickListener {
            val url = getString(R.string.url_github)
            val intent = Intent(Intent.ACTION_VIEW, url.toUri())
            startActivity(intent)
        }
        findViewById<Button>(R.id.btnChiudiInfo).setOnClickListener {
            finish()
        }
    } }

