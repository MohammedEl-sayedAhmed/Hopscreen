package io.github.mohammedelsayedahmed.hopscreen.usage

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import io.github.mohammedelsayedahmed.hopscreen.BuildConfig
import io.github.mohammedelsayedahmed.hopscreen.aa.AaServiceDiscovery
import io.github.mohammedelsayedahmed.hopscreen.aa.AndroidAutoServer
import io.github.mohammedelsayedahmed.hopscreen.settings.AppSettings
import io.github.mohammedelsayedahmed.hopscreen.settings.CarProfiles
import io.github.mohammedelsayedahmed.hopscreen.update.AppUpdates
import java.util.Locale

/** One end of an earlier app run, as `ApplicationExitInfo` gives it: its time (ms since 1970) and its reason. */
internal data class AppExit(val time: Long, val reason: Int)

/**
 * What the app reads for `active_month`, before the mappers below turn it into the values of [UsageTables]. The
 * Android reader is [UsageFacts.read]; a unit test fills it by hand.
 */
internal data class MonthInputs(
    val flavor: String,
    val versionName: String,
    /** `on`, `off` or `none`, from the flavor ([AppUpdates.usageValues]). */
    val updateCheck: String,
    /** `stable`, `preview` or `none`, from the flavor. */
    val updateChannel: String,
    val manufacturer: String?,
    val model: String?,
    val sdk: Int,
    /** `Build.SOC_MANUFACTURER`, or null below Android 12. */
    val soc: String?,
    /** The version name of Android Auto, or null when it is not installed. */
    val androidAuto: String?,
    val audioRoute: String,
    /** The custom picture size in effect, or null when the size is automatic. */
    val custom: Pair<Int, Int>?,
    /** The `aa_resolution` value, already mapped. */
    val aaResolution: String,
    val frameRate: Int,
    /** The name of the H.264 encoder, such as `c2.qti.avc.encoder`, or null when the phone has none. */
    val encoder: String?,
    val sendLocation: Boolean,
    val carProfiles: Int,
)

/**
 * The mappers of `active_month` and of the exit counts. Each one turns a value of the phone into a value of a fixed
 * list, or into a text after [UsagePatterns.text], so no other value can leave the phone.
 */
internal object UsageFacts {

    /** The values of `aa_resolution`. */
    val AA_RESOLUTIONS = listOf("480p", "720p", "1080p", "other")

    private const val AVC = MediaFormat.MIMETYPE_VIDEO_AVC
    private const val MAX_SIZE = 4_096
    private const val MAX_AA_PART = 99

    /** `Build.MANUFACTURER` as a maker of the list, or `other`. Redmi and POCO phones say `Xiaomi`. */
    fun phone(manufacturer: String?): String {
        val m = manufacturer.orEmpty().trim().lowercase(Locale.ROOT)
        return when {
            m.startsWith("samsung") -> "samsung"
            m.startsWith("xiaomi") || m.startsWith("redmi") || m.startsWith("poco") -> "xiaomi"
            m.startsWith("oppo") -> "oppo"
            m.startsWith("vivo") -> "vivo"
            m.startsWith("realme") -> "realme"
            m.startsWith("honor") -> "honor"
            m.startsWith("huawei") -> "huawei"
            m.startsWith("google") -> "google"
            m.startsWith("oneplus") -> "oneplus"
            m.startsWith("motorola") -> "motorola"
            m.startsWith("nokia") || m.startsWith("hmd global") -> "nokia"
            m.startsWith("tecno") -> "tecno"
            m.startsWith("infinix") -> "infinix"
            else -> "other"
        }
    }

    /** `Build.MODEL` after the text pattern of AgDR-0019: a model with a long number becomes `other`. */
    fun phoneModel(model: String?): String = UsagePatterns.text(model)

    /**
     * `Build.SOC_MANUFACTURER` as a chip maker of the list. `unknown` below Android 12 (SDK 31), where the field does
     * not exist, and when the phone does not say; `other` for a maker that is not in the list.
     */
    fun chip(sdk: Int, soc: String?): String {
        if (sdk < 31) return "unknown"
        val s = soc.orEmpty().trim().lowercase(Locale.ROOT)
        return when {
            s.isEmpty() || s == "unknown" -> "unknown"
            s == "qti" || s.startsWith("qualcomm") -> "qualcomm"
            s.startsWith("mediatek") || s == "mtk" -> "mediatek"
            s.startsWith("samsung") -> "samsung"
            s.startsWith("google") -> "google"
            s.startsWith("hisilicon") || s.startsWith("hisi") -> "hisilicon"
            s.startsWith("unisoc") || s.startsWith("spreadtrum") || s == "sprd" -> "unisoc"
            else -> "other"
        }
    }

    private val AA_VERSION = Regex("^([0-9]{1,2})\\.([0-9]{1,2})(?![0-9])")

    /**
     * The major and minor version of Android Auto from its version name, such as `15.3.651234-release`. 0 and 0 when
     * unknown.
     */
    fun aaVersion(versionName: String?): Pair<Int, Int> {
        val m = AA_VERSION.find(versionName.orEmpty().trim()) ?: return 0 to 0
        return m.groupValues[1].toInt().coerceAtMost(MAX_AA_PART) to m.groupValues[2].toInt().coerceAtMost(MAX_AA_PART)
    }

    /** An Android Auto picture of [width] x [height] by its short side: `480p`, `720p`, `1080p` or `other`. */
    fun aaResolution(width: Int, height: Int): String = when (minOf(width, height)) {
        480 -> "480p"
        720 -> "720p"
        1080 -> "1080p"
        else -> "other"
    }

    /** The frame-rate setting: `30`, `60`, or `other` for any other stored value. */
    fun fps(frameRate: Int): String = when (frameRate) {
        30 -> "30"
        60 -> "60"
        else -> "other"
    }

    /**
     * The maker class of an encoder from its codec name: `c2.qti.avc.encoder` and `OMX.qcom.video.encoder.avc` are
     * `qcom`. The software encoders of Android (`c2.android.*`, `OMX.google.*`) are `google-sw`.
     */
    fun encoder(codecName: String?): String {
        val n = codecName.orEmpty().trim().lowercase(Locale.ROOT)
        return when {
            n.startsWith("c2.android.") || n.startsWith("omx.google.") -> "google-sw"
            n.contains("qcom") || n.contains("qti") -> "qcom"
            n.contains("exynos") -> "exynos"
            n.contains("mtk") || n.contains("mediatek") -> "mtk"
            n.contains("hisi") -> "hisi"
            n.contains("unisoc") || n.contains("sprd") -> "unisoc"
            else -> "other"
        }
    }

    /** The number of saved car profiles as a range. */
    fun carsSaved(count: Int): String = when {
        count <= 0 -> "0"
        count == 1 -> "1"
        count == 2 -> "2"
        else -> "3+"
    }

    /** `preview` for a preview version such as `1.1.0-preview.4` (AgDR-0009), else `release`. */
    fun build(versionName: String): String = if (versionName.contains("-preview.")) "preview" else "release"

    /** The week count of an exit reason, or null for a reason that is not counted. */
    fun exitCount(reason: Int): WeekCount? = when (reason) {
        ApplicationExitInfo.REASON_CRASH -> WeekCount.CRASHES
        ApplicationExitInfo.REASON_ANR -> WeekCount.ANRS
        ApplicationExitInfo.REASON_CRASH_NATIVE -> WeekCount.NATIVE_CRASHES
        else -> null
    }

    /** The props of `active_month` from [i], without `month` and `install_age`, which the engine adds. */
    fun monthFacts(i: MonthInputs): Map<String, Any> {
        val (aaMajor, aaMinor) = aaVersion(i.androidAuto)
        val (width, height) = i.custom?.let { (w, h) -> w.coerceIn(0, MAX_SIZE) to h.coerceIn(0, MAX_SIZE) } ?: (0 to 0)
        return linkedMapOf(
            "flavor" to i.flavor,
            "build" to build(i.versionName),
            "update_check" to i.updateCheck,
            "update_channel" to i.updateChannel,
            "phone" to phone(i.manufacturer),
            "phone_model" to phoneModel(i.model),
            "chip" to chip(i.sdk, i.soc),
            "aa_major" to aaMajor,
            "aa_minor" to aaMinor,
            "audio_route" to i.audioRoute,
            "resolution" to if (i.custom != null) "custom" else "auto",
            "custom_width" to width,
            "custom_height" to height,
            "aa_resolution" to i.aaResolution,
            "fps_setting" to fps(i.frameRate),
            "encoder" to encoder(i.encoder),
            "send_location" to if (i.sendLocation) "on" else "off",
            "cars_saved" to carsSaved(i.carProfiles),
        )
    }

    // ---- the Android reads, on the usage thread ----

    /**
     * Reads the inputs of `active_month` on the phone. [lastAaResolution] is the value of the last Android Auto
     * session; without one, the value comes from the settings, as the next session would ask Android Auto.
     */
    fun read(context: Context, lastAaResolution: String?): MonthInputs {
        val (updateCheck, updateChannel) = AppUpdates.usageValues(context)
        val custom = if (AppSettings.resolutionMode(context) == AppSettings.ResolutionMode.CUSTOM) {
            AppSettings.customResolution(context)
        } else {
            null
        }
        val aa = lastAaResolution
            ?: AaServiceDiscovery.configFromSettings(context).resolution.let { aaResolution(it.width, it.height) }
        return MonthInputs(
            flavor = BuildConfig.FLAVOR,
            versionName = BuildConfig.VERSION_NAME,
            updateCheck = updateCheck,
            updateChannel = updateChannel,
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
            sdk = Build.VERSION.SDK_INT,
            soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MANUFACTURER else null,
            androidAuto = androidAutoVersion(context),
            audioRoute = AppSettings.aaAudioRoute(context).stored,
            custom = custom,
            aaResolution = aa,
            frameRate = AppSettings.frameRate(context),
            encoder = encoderName(),
            sendLocation = AppSettings.sendLocationToCar(context),
            carProfiles = CarProfiles.listProfiles(context).size,
        )
    }

    private fun androidAutoVersion(context: Context): String? = runCatching {
        context.packageManager.getPackageInfo(AndroidAutoServer.ANDROID_AUTO_PACKAGE, 0).versionName
    }.getOrNull()

    /** The first H.264 encoder of the phone's list, the one that `MediaCodec.createEncoderByType` picks. */
    private fun encoderName(): String? = runCatching {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .firstOrNull { it.isEncoder && it.supportedTypes.any { t -> t.equals(AVC, ignoreCase = true) } }?.name
    }.getOrNull()

    /** The app's earlier exits that Android still keeps. Android 11 (SDK 30) and newer; none below. */
    fun readExits(context: Context): List<AppExit> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return emptyList()
        return runCatching {
            context.getSystemService(ActivityManager::class.java)
                .getHistoricalProcessExitReasons(context.packageName, 0, MAX_EXITS)
                .map { AppExit(it.timestamp, it.reason) }
        }.getOrDefault(emptyList())
    }

    private const val MAX_EXITS = 16
}
