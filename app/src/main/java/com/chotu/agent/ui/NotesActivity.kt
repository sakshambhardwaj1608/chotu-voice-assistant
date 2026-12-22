package com.chotu.agent.ui

import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.chotu.agent.ChotuApplication
import com.chotu.agent.R
import com.chotu.agent.data.NotesStorage
import com.chotu.agent.data.PrefsManager

class NotesActivity : AppCompatActivity() {

    private lateinit var container: LinearLayout
    private lateinit var prefs: PrefsManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_notes)
        prefs = PrefsManager(this)
        container = findViewById(R.id.notesContainer)

        val etNew = findViewById<EditText>(R.id.etNewNote)
        findViewById<Button>(R.id.btnAddNote).setOnClickListener {
            val txt = etNew.text.toString().trim()
            if (txt.isNotEmpty()) {
                NotesStorage.addNote(this, txt)
                etNew.setText("")
                renderNotes()
            }
        }
        renderNotes()
    }

    private fun renderNotes() {
        container.removeAllViews()
        val notes = NotesStorage.getNotes(this)
        if (notes.isEmpty()) {
            val empty = TextView(this).apply {
                text = "No notes yet. Try saying: 'Note likho buy groceries'"
                setTextColor(Color.parseColor("#8B949E"))
                textSize = 14f
                setPadding(8, 24, 8, 8)
            }
            container.addView(empty)
            return
        }

        for (note in notes) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(Color.parseColor("#161B22"))
                setPadding(24, 20, 24, 20)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = 16 }
            }

            val tvText = TextView(this).apply {
                text = note.text
                setTextColor(Color.parseColor("#F0F6FC"))
                textSize = 15f
            }
            val tvTime = TextView(this).apply {
                text = note.timestamp
                setTextColor(Color.parseColor("#8B949E"))
                textSize = 11f
                setPadding(0, 6, 0, 8)
            }

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
            }
            val btnSpeak = Button(this).apply {
                text = "🔊 Read"
                setTextColor(Color.parseColor("#00D4FF"))
                setBackgroundColor(Color.parseColor("#21262D"))
                setOnClickListener {
                    (application as ChotuApplication).ttsManager.speak(note.text, prefs.selectedVoice, false)
                }
            }
            val btnDel = Button(this).apply {
                text = "Delete"
                setTextColor(Color.parseColor("#EF4444"))
                setBackgroundColor(Color.parseColor("#21262D"))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = 12 }
                setOnClickListener {
                    NotesStorage.deleteNote(this@NotesActivity, note.id)
                    renderNotes()
                }
            }
            row.addView(btnSpeak)
            row.addView(btnDel)
            card.addView(tvText)
            card.addView(tvTime)
            card.addView(row)
            container.addView(card)
        }
    }
}
