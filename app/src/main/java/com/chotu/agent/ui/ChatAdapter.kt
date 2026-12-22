package com.chotu.agent.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.chotu.agent.R

data class ChatItem(
    val isUser: Boolean,
    val badge: String,
    val text: String,
    val speakable: Boolean = false,
    val isHindi: Boolean = false
)

class ChatAdapter(
    private val items: MutableList<ChatItem>,
    private val onSpeakClick: (ChatItem) -> Unit
) : RecyclerView.Adapter<ChatAdapter.VH>() {

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val userRow: LinearLayout = v.findViewById(R.id.userBubbleRow)
        val tvUser: TextView = v.findViewById(R.id.tvUserMsg)
        val aiRow: LinearLayout = v.findViewById(R.id.aiBubbleRow)
        val tvBadge: TextView = v.findViewById(R.id.tvAiBadge)
        val tvAi: TextView = v.findViewById(R.id.tvAiMsg)
        val btnReplay: TextView = v.findViewById(R.id.btnReplayMsg)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_chat_message, parent, false)
        return VH(v)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        if (item.isUser) {
            holder.userRow.visibility = View.VISIBLE
            holder.aiRow.visibility = View.GONE
            holder.tvUser.text = item.text
        } else {
            holder.userRow.visibility = View.GONE
            holder.aiRow.visibility = View.VISIBLE
            holder.tvBadge.text = item.badge
            holder.tvAi.text = item.text
            holder.btnReplay.visibility = if (item.speakable) View.VISIBLE else View.GONE
            holder.btnReplay.setOnClickListener { onSpeakClick(item) }
        }
    }

    fun addItem(item: ChatItem) {
        items.add(item)
        notifyItemInserted(items.size - 1)
    }

    fun updateLastAiText(newText: String) {
        val idx = items.indexOfLast { !it.isUser }
        if (idx >= 0) {
            items[idx] = items[idx].copy(text = newText)
            notifyItemChanged(idx)
        }
    }
}
