// SPDX-License-Identifier: GPL-3.0
package com.headswap.desk.lab

import com.headswap.desk.aa.CarlifeAudio
import com.headswap.desk.aa.DesktopGeometryPolicy
import com.headswap.desk.aa.NativeDesktopGeometry
import org.junit.Assert.*
import org.junit.Test

class IntegrationTest {
    private val media = Media(1280,720,30,4000000,"BASELINE",Sound.PCM16_LE,48000)

    @Test fun selectOnlyObservedAccessories() {
        assertEquals(Protocol.CARLINK, Selection.usb("ICCOA","CarLink","1.0.0"))
        assertEquals(Protocol.CARLIFE, Selection.usb("Baidu","CarLife",null))
        assertNull(Selection.usb("ICCOA","CarLink","1.0.1"))
        assertNull(Selection.usb(null,null,null))
        assertThrows(IllegalArgumentException::class.java) { Selection.unique(Protocol.entries) { it } }
        assertThrows(IllegalArgumentException::class.java) { Selection.unique(listOf(1)) { null } }
    }
    @Test fun lanInputIsLiteralUnicast() {
        for (bad in listOf("localhost","224.0.0.1","127.0.0.1","0.0.0.0","1.2.3","192.0.2.256","1.2.3.04")) {
            assertThrows(IllegalArgumentException::class.java) { Selection.address(bad) }
        }
        assertEquals("192.0.2.1",Selection.address("192.0.2.1").hostAddress)
    }
    @Test fun mapAndRejectLetterbox() {
        val input = Input(0,1280,960,listOf(Pointer(3,300,120),Pointer(8,400,839)))
        assertEquals(listOf(Pointer(3,300,0),Pointer(8,400,719)),mapTouch(input,media))
        assertNull(mapTouch(input.copy(points=input.points+Pointer(9,400,840)),media))
        assertNull(mapTouch(input.copy(height=0),media))
        assertNotNull(mapTouch(input.copy(gesture=true),media))
        assertNotNull(mapTouch(input.copy(action=3),media))
        assertNull(mapTouch(input.copy(action=3,gesture=true),media))
        assertNull(mapTouch(input.copy(action=-1),media))
        repeat(10000) {
            val x=it*67%1280
            val y=it*17%720
            val touch=Input(2,2560,1440,listOf(Pointer(7,x*2,y*2)))
            assertEquals(Pointer(7,x,y),mapTouch(touch,media)!!.single())
        }
    }
    @Test fun limitsMatchDisplay() {
        for ((w,h) in listOf(640 to 480,1280 to 720,1600 to 900,1920 to 1080)) {
            assertTrue(DesktopGeometryPolicy.accepts(w,h))
            assertEquals(w,NativeDesktopGeometry(w,h).aaW)
        }
        assertFalse(DesktopGeometryPolicy.accepts(720,1280))
        assertFalse(DesktopGeometryPolicy.accepts(1921,1080))
    }
    @Test fun originalDesktopMediaCallbacksRespectLifetime() {
        var live=true
        val expected = byteArrayOf(0,0,0,1,0x65,1)
        val pcm=byteArrayOf(0,1,2,3)
        val stream = Stream(media,{live},{false},{bytes,time,key ->
            assertTrue(key)
            assertArrayEquals(expected,bytes)
            assertEquals(100L,time)
            true
        }, {bytes,time -> assertArrayEquals(pcm,bytes); assertEquals(120L,time); true})
        DesktopSink(stream,false,4000000,{}, { fail(it) }).use { sink ->
            assertTrue(sink.sendVideoTakeoverAt(expected,100))
            assertFalse(sink.beginAudio(CarlifeAudio.CH_MEDIA,CarlifeAudio.MEDIA_INIT,44100,2,16))
            assertTrue(sink.beginAudio(CarlifeAudio.CH_MEDIA,CarlifeAudio.MEDIA_INIT,48000,2,16))
            assertTrue(sink.sendAudioAt(CarlifeAudio.CH_MEDIA,CarlifeAudio.MEDIA_DATA,pcm,120))
            assertFalse(sink.sendAudioAt(CarlifeAudio.CH_TTS,CarlifeAudio.TTS_DATA,pcm,120))
            live=false
            assertFalse(sink.sendVideoAt(expected,130))
            assertFalse(sink.sendAudioAt(CarlifeAudio.CH_MEDIA,CarlifeAudio.MEDIA_DATA,pcm,140))
        }
        assertEquals(1L,stream.videoCount.get())
        assertEquals(1L,stream.audioCount.get())
    }
}
