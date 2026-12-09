package io.github.mohammedelsayedahmed.hopscreen.aa

import io.github.mohammedelsayedahmed.hopscreen.diagnostics.ProtocolSniffer

/**
 * The log line of one message on a service channel: the channel, the message, the size and, when
 * the protocol sniffer is on, a hex preview of the first bytes.
 *
 * Some messages carry personal data, so their line gets [OMITTED] in place of the bytes (#134):
 * - every message on the phone-status channel (calls: number, caller name, picture),
 * - the song data (message 0x8003) on the media-status channel (title, artist, album, art),
 * - every message on the media-browser channel (song and playlist names),
 * - every message on the generic-notification channel (notification text).
 * The export masks no value inside hex, so these bytes must never reach the log file.
 */
internal object AaMessageLine {

    /** Written in place of the hex preview of a message that holds personal data. */
    const val OMITTED = "[hex omitted: personal data]"

    /** True when a message with [messageId] on [channelId] can hold personal data. */
    fun holdsPersonalData(channelId: Int, messageId: Int?): Boolean = when (channelId) {
        AaServiceDiscovery.CHANNEL_PHONE_STATUS,
        AaServiceDiscovery.CHANNEL_MEDIA_BROWSER,
        AaServiceDiscovery.CHANNEL_GENERIC_NOTIFICATION,
        -> true
        AaServiceDiscovery.CHANNEL_MEDIA_PLAYBACK_STATUS -> messageId == AaStatusLog.MSG_PLAYBACK_METADATA
        else -> false
    }

    /** The line for [body], the message with [messageId] on [channelId]; [sniffing] adds the preview. */
    fun text(channelId: Int, messageId: Int?, body: ByteArray, sniffing: Boolean): String {
        val preview = when {
            !sniffing -> ""
            holdsPersonalData(channelId, messageId) -> " $OMITTED"
            else -> " " + ProtocolSniffer.hexPreview(body)
        }
        return "MESSAGE on ${AaFraming.channelName(channelId)} " +
            "${AaFraming.controlMessageName(messageId ?: -1)} (${body.size}B)$preview"
    }
}
