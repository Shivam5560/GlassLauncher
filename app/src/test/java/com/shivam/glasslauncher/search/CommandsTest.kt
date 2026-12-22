package com.shivam.glasslauncher.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CommandsTest {

    @Test fun timers() {
        fun secs(q: String) = (Commands.parse(q) as? Command.Timer)?.seconds
        assertEquals(600, secs("timer 10 min"))
        assertEquals(600, secs("Timer  10"))
        assertEquals(600, secs("set a timer for 10 minutes"))
        assertEquals(300, secs("5 min timer"))
        assertEquals(4800, secs("timer 1 hour and 20 min"))
        assertEquals(5400, secs("timer 1h30"))
        assertEquals(5400, secs("timer 1.5 hours"))
        assertEquals(90, secs("start a timer for 90s"))
        assertNull(secs("timer 0"))
        assertNull(secs("timer 30 hours"))
        assertNull(secs("timer"))
        assertNull(secs("timer app"))
        assertNull(secs("timer 10 apples"))
    }

    @Test fun alarms() {
        fun at(q: String) = (Commands.parse(q) as? Command.Alarm)?.let { it.hour to it.minute }
        assertEquals(6 to 30, at("alarm 6:30"))
        assertEquals(6 to 30, at("Alarm 6.30 am"))
        assertEquals(18 to 0, at("set an alarm for 6 pm"))
        assertEquals(18 to 45, at("alarm at 18:45"))
        assertEquals(0 to 5, at("alarm 12:05am"))
        assertEquals(12 to 0, at("alarm 12 p.m."))
        assertEquals(7 to 0, at("wake me up at 7"))
        assertEquals(6 to 30, at("6:30 alarm"))
        assertNull(at("alarm 25:00"))
        assertNull(at("alarm 6:75"))
        assertNull(at("alarm 13 pm"))
        assertNull(at("alarm clock"))
    }

    @Test fun torchAndCalls() {
        assertEquals(Command.Torch(true), Commands.parse("torch on"))
        assertEquals(Command.Torch(false), Commands.parse("turn off the flashlight"))
        assertEquals(Command.Torch(true), Commands.parse("Turn the torch on"))
        assertNull(Commands.parse("torch"))
        assertNull(Commands.parse("torch on off"))
        assertEquals(Command.Call("mum", null), Commands.parse("call Mum"))
        assertEquals(Command.Call("+91 98765 43210", "+919876543210"), Commands.parse("call +91 98765 43210"))
        assertNull(Commands.parse("calls"))
        assertNull(Commands.parse("whatsapp"))
    }

    @Test fun picksTheRightPerson() {
        fun c(name: String, number: String? = "1") = ContactResult(name.hashCode().toLong(), name, number, null)
        assertEquals("Mum", Commands.pick("mum", listOf(c("Mumbai Cabs"), c("Mum Office"), c("Mum")))?.name)
        assertEquals("Mummy", Commands.pick("mum", listOf(c("Mummy")))?.name)
        // Two who only start that way: nobody is called by guesswork.
        assertNull(Commands.pick("mum", listOf(c("Mummy"), c("Mumbai Cabs"))))
        assertNull(Commands.pick("mum", listOf(c("Mum", null))))
    }
}
