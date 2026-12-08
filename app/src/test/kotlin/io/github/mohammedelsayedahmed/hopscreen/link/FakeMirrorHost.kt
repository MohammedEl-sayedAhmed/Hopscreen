package io.github.mohammedelsayedahmed.hopscreen.link

/** Records every [MirrorHost] callback a channel fires, for assertions. */
class FakeMirrorHost(private val startVideoResult: Boolean = true) : MirrorHost {
    val capturedConfigs = mutableListOf<CaptureConfig>()
    /** Action, x and y of the first finger of each touch. */
    val touches = mutableListOf<Triple<Int, Int, Int>>()
    val carTouches = mutableListOf<CarTouch>()
    val keys = mutableListOf<Int>()
    val opened = mutableListOf<MirrorStream>()
    val closed = mutableListOf<MirrorStream>()
    val frameRequests = mutableListOf<MirrorStream>()
    var startVideoCalls = 0
    /** How often the car proved that it shows the picture. */
    var shownCalls = 0

    override fun onCaptureConfig(config: CaptureConfig) {
        capturedConfigs.add(config)
    }

    override fun onStartVideo(): Boolean {
        startVideoCalls++
        return startVideoResult
    }

    override fun onTouch(touch: CarTouch) {
        carTouches.add(touch)
        val first = touch.points.first()
        touches.add(Triple(touch.action, first.x.toInt(), first.y.toInt()))
    }

    override fun onCarShowsPicture() {
        shownCalls++
    }

    override fun onKey(key: Int) {
        keys.add(key)
    }

    override fun onDataStreamOpen(stream: MirrorStream) {
        opened.add(stream)
    }

    override fun onDataStreamClosed(stream: MirrorStream) {
        closed.add(stream)
    }

    override fun onFrameRequested(stream: MirrorStream) {
        frameRequests.add(stream)
    }
}
