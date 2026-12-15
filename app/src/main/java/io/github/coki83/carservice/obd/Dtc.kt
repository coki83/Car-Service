package io.github.coki83.carservice.obd

/** A diagnostic trouble code such as P0401, with a short description when it is a known generic code. */
data class Dtc(val code: String) {
    val description: String? get() = DtcNames.describe(code)
}

/** Pure parsing of ELM327 answers for the OBD-II trouble code services (03, 07, 0A). No Android here, so it is unit tested. */
object DtcParser {

    /**
     * Parse the raw answer to service 03 (stored), 07 (pending) or 0A (permanent) codes.
     * Handles single and multiple ECUs, the older protocols (6 data bytes per line, padded with 0000)
     * and CAN (a count byte after the service byte, multi-frame answers with "0:", "1:" line prefixes).
     * Expects headers off (ATH0). Returns codes without duplicates, in the order the car sent them.
     */
    fun parse(raw: String, service: Int): List<Dtc> {
        val responseByte = 0x40 + service
        val codes = LinkedHashSet<String>()
        for (msg in messages(raw)) {
            if (msg.isEmpty() || msg[0] != responseByte) continue
            var data = msg.drop(1)
            // CAN answers carry a count byte, so the payload length is odd; older protocols send pairs only.
            if (data.size % 2 == 1) data = data.drop(1)
            for (i in 0 until data.size - 1 step 2) {
                val a = data[i]; val b = data[i + 1]
                if (a == 0 && b == 0) continue
                codes += decode(a, b)
            }
        }
        return codes.map { Dtc(it) }
    }

    /** Two bytes to a code: top 2 bits pick P/C/B/U, the rest are four hex digits. */
    fun decode(a: Int, b: Int): String {
        val letter = "PCBU"[(a shr 6) and 0x3]
        val d1 = (a shr 4) and 0x3
        val d2 = a and 0xF
        return "%c%d%X%02X".format(letter, d1, d2, b)
    }

    /** True when the answer to service 04 confirms the codes were cleared. */
    fun clearedOk(raw: String): Boolean = lines(raw).any { it.replace(" ", "").uppercase().startsWith("44") }

    /** True when the adapter said the car has nothing to report (no codes). */
    fun noData(raw: String): Boolean = raw.uppercase().contains("NO DATA")

    private fun lines(raw: String): List<String> =
        raw.split('\r', '\n').map { it.trim() }.filter { it.isNotEmpty() }

    /** Split a raw answer into messages of bytes, joining CAN multi-frame answers. */
    internal fun messages(raw: String): List<List<Int>> {
        val out = mutableListOf<List<Int>>()
        var frame: MutableList<Int>? = null
        var frameLen = -1
        for (line0 in lines(raw)) {
            val line = line0.uppercase()
            val numbered = Regex("^([0-9A-F]):\\s*(.*)$").find(line)
            when {
                numbered != null -> {
                    val bytes = hexBytes(numbered.groupValues[2]) ?: continue
                    if (numbered.groupValues[1] == "0" || frame == null) {
                        frame?.let { out += trim(it, frameLen) }
                        frame = mutableListOf()
                    }
                    frame!!.addAll(bytes)
                }
                // Length line before a multi-frame answer, e.g. "00A" (three hex digits, no spaces).
                Regex("^[0-9A-F]{3}$").matches(line) -> {
                    frame?.let { out += trim(it, frameLen) }
                    frame = null
                    frameLen = line.toInt(16)
                }
                else -> {
                    val bytes = hexBytes(line) ?: continue // SEARCHING..., NO DATA, STOPPED, ?
                    out += bytes
                }
            }
        }
        frame?.let { out += trim(it, frameLen) }
        return out
    }

    private fun trim(bytes: List<Int>, len: Int) = if (len in 1..bytes.size) bytes.take(len) else bytes

    private fun hexBytes(s: String): List<Int>? {
        val clean = s.replace(" ", "")
        if (clean.isEmpty() || clean.length % 2 != 0 || !clean.all { it in '0'..'9' || it in 'A'..'F' }) return null
        return clean.chunked(2).map { it.toInt(16) }
    }
}

/** Short English names for common generic (SAE) codes. Manufacturer codes (P1xxx etc.) are shown without a name. */
object DtcNames {
    fun describe(code: String): String? = names[code] ?: generic(code)

    private fun generic(code: String): String? = when {
        code == "P0300" -> "Random/multiple cylinder misfire"
        code.startsWith("P030") -> "Cylinder ${code.last()} misfire"
        code[1] == '1' || code[1] == '3' -> "Manufacturer-specific code (look it up for your car's make)"
        code.startsWith("U0") -> "Communication fault between control units"
        else -> null
    }

    private val names = mapOf(
        "P0016" to "Crankshaft/camshaft position correlation",
        "P0087" to "Fuel rail pressure too low",
        "P0088" to "Fuel rail pressure too high",
        "P0089" to "Fuel pressure regulator performance",
        "P0093" to "Fuel system leak detected",
        "P0100" to "Mass air flow (MAF) sensor circuit",
        "P0101" to "Mass air flow (MAF) sensor range/performance",
        "P0102" to "Mass air flow (MAF) sensor low input",
        "P0103" to "Mass air flow (MAF) sensor high input",
        "P0105" to "Manifold pressure (MAP) sensor circuit",
        "P0106" to "Manifold pressure (MAP) sensor range/performance",
        "P0110" to "Intake air temperature sensor circuit",
        "P0115" to "Coolant temperature sensor circuit",
        "P0117" to "Coolant temperature sensor low",
        "P0118" to "Coolant temperature sensor high",
        "P0128" to "Coolant thermostat (engine stays too cold)",
        "P0130" to "O2 sensor circuit (bank 1 sensor 1)",
        "P0171" to "System too lean (bank 1)",
        "P0172" to "System too rich (bank 1)",
        "P0190" to "Fuel rail pressure sensor circuit",
        "P0191" to "Fuel rail pressure sensor range/performance",
        "P0201" to "Injector circuit, cylinder 1",
        "P0202" to "Injector circuit, cylinder 2",
        "P0203" to "Injector circuit, cylinder 3",
        "P0204" to "Injector circuit, cylinder 4",
        "P0234" to "Turbo overboost",
        "P0235" to "Turbo boost sensor circuit",
        "P0299" to "Turbo underboost",
        "P0335" to "Crankshaft position sensor circuit",
        "P0340" to "Camshaft position sensor circuit",
        "P0380" to "Glow plug circuit",
        "P0381" to "Glow plug indicator circuit",
        "P0400" to "Exhaust gas recirculation (EGR) flow",
        "P0401" to "EGR flow insufficient",
        "P0402" to "EGR flow excessive",
        "P0403" to "EGR control circuit",
        "P0404" to "EGR range/performance",
        "P0405" to "EGR sensor A low",
        "P0406" to "EGR sensor A high",
        "P0420" to "Catalyst efficiency below threshold (bank 1)",
        "P0440" to "Evaporative emission system",
        "P0442" to "Evaporative emission system small leak",
        "P0455" to "Evaporative emission system large leak",
        "P0470" to "Exhaust pressure sensor",
        "P0500" to "Vehicle speed sensor",
        "P0505" to "Idle control system",
        "P0560" to "System voltage",
        "P0562" to "System voltage low",
        "P0563" to "System voltage high",
        "P0600" to "Control module communication",
        "P0605" to "Control module ROM error",
        "P0700" to "Transmission control system fault",
        "P0704" to "Clutch switch input",
        "P2002" to "Diesel particulate filter efficiency below threshold",
        "P2263" to "Turbo boost system performance",
        "P242F" to "Diesel particulate filter restriction (ash)",
        "P2452" to "DPF pressure sensor circuit",
        "P2453" to "DPF pressure sensor range/performance",
        "P2463" to "Diesel particulate filter soot accumulation",
    )
}
