// SPDX-License-Identifier: GPL-3.0
package com.headswap.desk.lab

import carlife.phone.sdk.*

class LifePort(endpoint: Endpoint, observer: Observer, retries: Int = 2) : Connection {
    private val session = ProjectionSession(endpoint, object : Listener {
        override fun onEvent(event: Event) =
            observer.event(event.phase.name, event.attempt, event.elapsedMs, event.reason?.name)
        override fun onStream(output: Output) {
            val f = output.format
            observer.stream(Stream(Media(f.width, f.height, f.fps, f.bitrate, f.avc.name,
                Sound.valueOf(f.audio.name), f.sampleRate), { output.active },
                output::configure, output::video, output::audio))
        }
        override fun onKeyFrameRequest() = observer.idr()
        override fun onKey(code: Int, action: Int?, modifiers: Int) = observer.key(code, action)
        override fun onTouch(touch: Touch) = observer.touch(Input(touch.action, touch.width, touch.height,
            touch.points.map { Pointer(it.id, it.x, it.y) }, touch.gesture))
    }, retries)
    override fun start() { session.start() }
    override fun close() = session.close()
    override fun awaitClosed(timeout: Long) = session.awaitClosed(timeout)
    override fun summary() = session.diagnostics().let {
        "accepted video=${it.videoFrames} audio=${it.audioPackets} dropped=${it.dropped} callbackErrors=${it.callbackErrors}"
    }
}
