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
import com.chotu.agent.agent.AgentScheduler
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
                renderAll()
            }
        }
        renderAll()
    }

    private fun renderAll() {
        container.removeAllViews()

        // Scheduled Tasks Section
        val tasks = AgentScheduler.getTasks(this)
        val hdrTasks = TextView(this).apply {
            text = "Scheduled Tasks (${tasks.size})"
            setTextColor(Color.parseColor("#38BDF8"))
            textSize = 15f
            setPadding(4, 8, 4, 10)
        }
        container.addView(hdrTasks)

        if (tasks.isEmpty()) {
            container.addView(TextView(this).apply {
                text = "No scheduled tasks. Say: '10 minute baad yaad dilana pani pina hai'"
                setTextColor(Color.parseColor("#64748B"))
                textSize = 12f
                setPadding(4, 0, 4, 16)
            })
        } else {
            for (t in tasks) {
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundColor(Color.parseColor("#121826"))
                    setPadding(22, 18, 22, 18)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = 12 }
                }
                card.addView(TextView(this).apply {
                    text = t.commandText
                    setTextColor(Color.parseColor("#F8FAFC"))
                    textSize = 14f
                })
                card.addView(TextView(this).apply {
                    text = "${t.formattedTime()}${if (t.repeatDaily) " • Daily" else ""}"
                    setTextColor(Color.parseColor("#10B981"))
                    textSize = 11f
                    setPadding(0, 4, 0, 8)
                })
                card.addView(Button(this).apply {
                    text = "Cancel Task"
                    setTextColor(Color.parseColor("#EF4444"))
                    setBackgroundColor(Color.parseColor("#1E293B"))
                    setOnClickListener {
                        AgentScheduler.removeTask(this@NotesActivity, t.id)
                        renderAll()
                    }
                })
                container.addView(card)
            }
        }

        // Offline Notes Section
        val notes = NotesStorage.getNotes(this)
        container.addView(TextView(this).apply {
            text = "Offline Notes (${notes.size})"
            setTextColor(Color.parseColor("#A78BFA"))
            textSize = 15f
            setPadding(4, 14, 4, 10)
        })

        if (notes.isEmpty()) {
            container.addView(TextView(this).apply {
                text = "No notes yet. Say: 'Note likho buy milk'"
                setTextColor(Color.parseColor("#64748B"))
                textSize = 12f
            })
            return
        }

        for (note in notes) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(Color.parseColor("#121826"))
                setPadding(22, 18, 22, 18)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = 12 }
            }
            card.addView(TextView(this).apply {
                text = note.text
                setTextColor(Color.parseColor("#F8FAFC"))
                textSize = 14f
            })
            card.addView(TextView(this).apply {
                text = note.timestamp
                setTextColor(Color.parseColor("#94A3B8"))
                textSize = 11f
                setPadding(0, 4, 0, 8)
            })

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
            }
            row.addView(Button(this).apply {
                text = "🔊 Read"
                setTextColor(Color.parseColor("#38BDF8"))
                setBackgroundColor(Color.parseColor("#1E293B"))
                setOnClickListener {
                    (application as ChotuApplication).ttsManager.speak(note.text, prefs.selectedVoice, false)
                }
            })
            row.addView(Button(this).apply {
                text = "Delete"
                setTextColor(Color.parseColor("#EF4444"))
                setBackgroundColor(Color.parseColor("#1E293B"))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = 10 }
                setOnClickListener {
                    NotesStorage.deleteNote(this@NotesActivity, note.id)
                    renderAll()
                }
            })
            card.addView(row)
            container.addView(card)
        }
    }
}
