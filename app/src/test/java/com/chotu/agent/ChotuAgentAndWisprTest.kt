package com.chotu.agent

import com.chotu.agent.agent.AgentAction
import com.chotu.agent.agent.ChotuAgentBrain
import com.chotu.agent.ime.WisprTextCleaner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChotuAgentAndWisprTest {

    @Test
    fun testWhatsAppHinglishCommand() {
        val res = ChotuAgentBrain.process("Manu ko WhatsApp pe message bhej ki main 5 minute mein aa raha hoon")
        assertTrue(res.action is AgentAction.SendWhatsApp)
        val wa = res.action as AgentAction.SendWhatsApp
        assertEquals("Manu", wa.contactName)
        assertEquals("main 5 minute mein aa raha hoon", wa.message)
    }

    @Test
    fun testWhatsAppDevanagariCommand() {
        val res = ChotuAgentBrain.process("मानू को व्हाट्सएप पर मैसेज भेज कि मैं आ रहा हूँ")
        assertTrue(res.action is AgentAction.SendWhatsApp)
        val wa = res.action as AgentAction.SendWhatsApp
        assertEquals("मानू", wa.contactName)
        assertEquals("मैं आ रहा हूँ", wa.message)
    }

    @Test
    fun testWhatsAppEnglishCommand() {
        val res = ChotuAgentBrain.process("Send a WhatsApp message to Manu saying meeting starts now")
        assertTrue(res.action is AgentAction.SendWhatsApp)
        val wa = res.action as AgentAction.SendWhatsApp
        assertEquals("Manu", wa.contactName)
        assertEquals("meeting starts now", wa.message)
    }

    @Test
    fun testOpenAppAndWebSearch() {
        val yt = ChotuAgentBrain.process("YouTube kholo")
        assertEquals(AgentAction.OpenApp("YouTube"), yt.action)

        val search = ChotuAgentBrain.process("Search weather in Delhi")
        assertEquals(AgentAction.WebSearch("weather in Delhi"), search.action)

        val browse = ChotuAgentBrain.process("Browse wikipedia.org")
        assertEquals(AgentAction.OpenUrl("https://wikipedia.org"), browse.action)
    }

    @Test
    fun testYouTubeMapsNotesBatteryMath() {
        val ytPlay = ChotuAgentBrain.process("YouTube pe lo-fi music chalao")
        assertEquals(AgentAction.YouTubeSearch("lo-fi music"), ytPlay.action)

        val maps = ChotuAgentBrain.process("Maps pe nearest petrol pump dikhao")
        assertEquals(AgentAction.MapsNavigate("nearest petrol pump"), maps.action)

        val note = ChotuAgentBrain.process("Note likho call Manu at 5 pm")
        assertEquals(AgentAction.SaveNote("call Manu at 5 pm"), note.action)

        val bat = ChotuAgentBrain.process("Battery kitni hai")
        assertEquals(AgentAction.CheckBattery, bat.action)

        val pct = ChotuAgentBrain.process("1200 ka 18 percent kitna hota hai")
        assertTrue(pct.action is AgentAction.SpeakReply)
        assertEquals("The answer is 216.", pct.replyText)
    }

    @Test
    fun testPhoneticSpeechNormalizationAndWakeWord() {
        val flash = ChotuAgentBrain.process("Hello Nova open flash light")
        assertEquals(AgentAction.ToggleFlashlight(true), flash.action)

        val waOpen = ChotuAgentBrain.process("okay nova open what's up")
        assertEquals(AgentAction.OpenApp("WhatsApp"), waOpen.action)

        val flashOff = ChotuAgentBrain.process("flashlight band karo")
        assertEquals(AgentAction.ToggleFlashlight(false), flashOff.action)
    }

    @Test
    fun testAgenticSchedulerAndMultiStepPlan() {
        val sched = ChotuAgentBrain.process("10 minute baad yaad dilana pani pina hai")
        assertTrue(sched.action is AgentAction.ScheduleTask)
        val st = sched.action as AgentAction.ScheduleTask
        assertEquals(600L, st.delaySeconds)
        assertEquals("pani pina hai", st.commandText)

        val plan = ChotuAgentBrain.processPlan("Hello Nova open flashlight and open WhatsApp")
        assertEquals(2, plan.size)
        assertEquals(AgentAction.ToggleFlashlight(true), plan[0].action)
        assertEquals(AgentAction.OpenApp("WhatsApp"), plan[1].action)
    }

    @Test
    fun testEmailAndGmailActions() {
        val sendHi = ChotuAgentBrain.process("Raj ko email bhej ki kal meeting hai")
        assertTrue(sendHi.action is AgentAction.SendEmail)
        val em = sendHi.action as AgentAction.SendEmail
        assertEquals("Raj", em.recipient)
        assertEquals("kal meeting hai", em.body)

        val check = ChotuAgentBrain.process("Email check karo")
        assertEquals(AgentAction.OpenEmail, check.action)

        val gmail = ChotuAgentBrain.process("Open Gmail")
        assertEquals(AgentAction.OpenEmail, gmail.action)
    }

    @Test
    fun testWisprFlowTextCleanup() {
        val raw = "uh hello manu comma can you umm send the report full stop new line how are you"
        val cleaned = WisprTextCleaner.clean(raw, smartCleanup = true)
        assertEquals("Hello manu, can you send the report.\nHow are you", cleaned)

        val q = WisprTextCleaner.clean("umm what time is the meeting", smartCleanup = true)
        assertEquals("What time is the meeting?", q)
    }
}
