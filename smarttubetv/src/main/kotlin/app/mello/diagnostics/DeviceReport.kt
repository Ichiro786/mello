package app.mello.diagnostics

import android.app.ActivityManager
import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Debug
import android.os.Process
import android.os.StatFs
import android.view.Display
import org.json.JSONArray
import org.json.JSONObject

/**
 * What this TV is: hardware, memory, display, every decoder and the network type. No account,
 * serial number, Android ID, IP address or MAC address is read.
 */
object DeviceReport {

    fun build(context: Context): JSONObject = JSONObject().apply {
        put("device", device())
        put("memory", memory(context))
        put("storage", storage(context))
        put("display", display(context))
        put("network", network(context))
        put("decoders", decoders())
    }

    private fun device() = JSONObject().apply {
        put("manufacturer", Build.MANUFACTURER)
        put("brand", Build.BRAND)
        put("model", Build.MODEL)
        put("product", Build.PRODUCT)
        put("device", Build.DEVICE)
        put("board", Build.BOARD)
        put("hardware", Build.HARDWARE)
        if (Build.VERSION.SDK_INT >= 31) put("socModel", Build.SOC_MODEL)
        put("api", Build.VERSION.SDK_INT)
        put("release", Build.VERSION.RELEASE)
        put("securityPatch", Build.VERSION.SECURITY_PATCH)
        put("buildId", Build.ID)
        put("fingerprint", Build.FINGERPRINT)
        put("supportedAbis", JSONArray(Build.SUPPORTED_ABIS.toList()))
        put("process64Bit", Process.is64Bit())
        put("kernel", System.getProperty("os.version"))
    }

    fun memory(context: Context) = JSONObject().apply {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        put("totalMb", info.totalMem / MB)
        put("availableMb", info.availMem / MB)
        put("lowMemoryThresholdMb", info.threshold / MB)
        put("lowMemoryNow", info.lowMemory)
        put("memoryClassMb", am.memoryClass)
        put("largeMemoryClassMb", am.largeMemoryClass)
        put("isLowRamDevice", am.isLowRamDevice)
        put("appPssKb", Debug.getPss())
        val rt = Runtime.getRuntime()
        put("appJavaHeapUsedMb", (rt.totalMemory() - rt.freeMemory()) / MB)
        put("appJavaHeapMaxMb", rt.maxMemory() / MB)
    }

    private fun storage(context: Context) = JSONObject().apply {
        runCatching {
            val fs = StatFs(context.filesDir.absolutePath)
            put("dataTotalMb", fs.totalBytes / MB)
            put("dataAvailableMb", fs.availableBytes / MB)
        }
    }

    private fun display(context: Context) = JSONObject().apply {
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        val d = dm.getDisplay(Display.DEFAULT_DISPLAY) ?: return@apply
        val metrics = context.resources.displayMetrics
        put("densityDpi", metrics.densityDpi)
        put("density", metrics.density.toDouble())
        put("windowPx", "${metrics.widthPixels}x${metrics.heightPixels}")
        val mode = d.mode
        put("activeMode", modeJson(mode))
        put("modes", JSONArray(d.supportedModes.map { modeJson(it) }))
        @Suppress("DEPRECATION")
        put("refreshRate", d.refreshRate.toDouble())
        put("isHdr", d.isHdr)
        put("isWideColorGamut", d.isWideColorGamut)
        val hdr = d.hdrCapabilities
        put("hdrTypes", JSONArray(hdr?.supportedHdrTypes?.map { hdrName(it) } ?: emptyList<String>()))
        if (hdr != null) {
            put("hdrMaxLuminance", hdr.desiredMaxLuminance.toDouble())
            put("hdrMinLuminance", hdr.desiredMinLuminance.toDouble())
        }
        if (Build.VERSION.SDK_INT >= 31) put("alternativeRefreshRates", JSONArray(mode.alternativeRefreshRates.map { it.toDouble() }))
    }

    private fun modeJson(m: Display.Mode) = JSONObject().apply {
        put("id", m.modeId)
        put("size", "${m.physicalWidth}x${m.physicalHeight}")
        put("hz", m.refreshRate.toDouble())
    }

    private fun hdrName(type: Int) = when (type) {
        Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> "DolbyVision"
        Display.HdrCapabilities.HDR_TYPE_HDR10 -> "HDR10"
        Display.HdrCapabilities.HDR_TYPE_HLG -> "HLG"
        Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS -> "HDR10+"
        else -> "type$type"
    }

    private fun network(context: Context) = JSONObject().apply {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        put("connected", caps != null)
        if (caps != null) {
            put("transport", when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "vpn"
                else -> "other"
            })
            put("downstreamKbps", caps.linkDownstreamBandwidthKbps)
            put("validated", caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
        }
        put("metered", cm.isActiveNetworkMetered)
    }

    /** Every decoder (encoders are left out): what it decodes and how far. */
    fun decoders(): JSONArray {
        val out = JSONArray()
        val infos = runCatching { MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos }.getOrDefault(emptyArray())
        for (info in infos) {
            if (info.isEncoder) continue
            val codec = JSONObject()
            codec.put("name", info.name)
            if (Build.VERSION.SDK_INT >= 29) {
                codec.put("canonical", info.canonicalName)
                codec.put("hardware", info.isHardwareAccelerated)
                codec.put("softwareOnly", info.isSoftwareOnly)
                codec.put("vendor", info.isVendor)
                codec.put("alias", info.isAlias)
            }
            val types = JSONArray()
            for (type in info.supportedTypes) {
                val caps = runCatching { info.getCapabilitiesForType(type) }.getOrNull() ?: continue
                types.put(typeJson(type, caps))
            }
            codec.put("types", types)
            out.put(codec)
        }
        return out
    }

    private fun typeJson(type: String, caps: MediaCodecInfo.CodecCapabilities) = JSONObject().apply {
        put("mime", type)
        put("profileLevels", JSONArray(caps.profileLevels.map { "${it.profile}/${it.level}" }.distinct()))
        put("secure", caps.isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_SecurePlayback))
        put("tunneled", caps.isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_TunneledPlayback))
        put("adaptive", caps.isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_AdaptivePlayback))
        put("maxInstances", caps.maxSupportedInstances)
        caps.videoCapabilities?.let { v ->
            put("maxSize", "${v.supportedWidths.upper}x${v.supportedHeights.upper}")
            put("bitrateMaxKbps", v.bitrateRange.upper / 1000)
            val checks = JSONObject()
            for ((label, w, h, fps) in listOf(
                Check("1080p30", 1920, 1080, 30.0), Check("1080p60", 1920, 1080, 60.0),
                Check("1440p60", 2560, 1440, 60.0), Check("2160p30", 3840, 2160, 30.0), Check("2160p60", 3840, 2160, 60.0),
            )) {
                checks.put(label, runCatching { v.areSizeAndRateSupported(w, h, fps) }.getOrDefault(false))
            }
            put("supports", checks)
            runCatching { put("maxFps1080p", v.getSupportedFrameRatesFor(1920, 1080).upper) }
        }
        caps.audioCapabilities?.let { a ->
            put("maxChannels", a.maxInputChannelCount)
            put("sampleRates", JSONArray(a.supportedSampleRates?.toList() ?: emptyList<Int>()))
        }
    }

    private data class Check(val label: String, val w: Int, val h: Int, val fps: Double)

    private const val MB = 1024L * 1024L
}
