package com.autoinstaller

import android.content.Context
import android.os.Build
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.ByteArrayInputStream
import java.io.File
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date

/** Phone-er nijer ADB-te connect kore APK install kore (Wireless debugging ba tcpip 5555). */
class Adb private constructor(ctx: Context) : AbsAdbConnectionManager() {
    private val privKey: PrivateKey
    private val cert: Certificate

    init {
        setApi(Build.VERSION.SDK_INT)
        val kf = File(ctx.filesDir, "adb.key")
        val cf = File(ctx.filesDir, "adb.crt")
        val cfy = CertificateFactory.getInstance("X.509")
        if (kf.exists() && cf.exists()) {
            privKey = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(kf.readBytes()))
            cert = cfy.generateCertificate(cf.inputStream())
        } else {
            val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
            val n = X500Name("CN=AutoInstaller")
            val now = System.currentTimeMillis()
            val holder = JcaX509v3CertificateBuilder(
                n, BigInteger.valueOf(now), Date(now - 86_400_000L),
                Date(now + 3650L * 86_400_000L), n, kp.public
            ).build(JcaContentSignerBuilder("SHA256withRSA").build(kp.private))
            privKey = kp.private
            cert = cfy.generateCertificate(ByteArrayInputStream(holder.encoded))
            kf.writeBytes(kp.private.encoded)
            cf.writeBytes(cert.encoded)
        }
    }

    override fun getPrivateKey(): PrivateKey = privKey
    override fun getCertificate(): Certificate = cert
    override fun getDeviceName(): String = "AutoInstaller"

    /** Je kono adb service (shell:, exec:, tcpip: ...) chalay, output ferot dey */
    fun rawService(dest: String): String {
        val s = openStream(dest)
        val out = s.openInputStream().bufferedReader().readText()
        s.close()
        return out
    }

    fun run(cmd: String): String = rawService("exec:$cmd")

    private fun tryConnect(port: Int): Boolean =
        try { connect("127.0.0.1", port); isConnected } catch (e: Exception) { false }

    /** Wireless debugging: mDNS diye port khuje, na pele saved port */
    fun connectWireless(ctx: Context): Boolean {
        val p = ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE)
        val port = Mdns.find(ctx, "_adb-tls-connect._tcp.", 4000)
            ?: p.getString("port", "")?.toIntOrNull()
            ?: return false
        return tryConnect(port)
    }

    private fun alive(): Boolean =
        try { rawService("shell:echo ok").contains("ok") } catch (e: Exception) { false }

    /** adbd-ke 5555 TCP port-e chalay (Wi-Fi charao 127.0.0.1:5555-e connect kora jay). null = shofol */
    fun enableTcpip(): String? {
        return try {
            rawService("tcpip:$TCP_PORT")
            try { disconnect() } catch (e: Exception) { }
            repeat(8) {
                Thread.sleep(500)
                if (tryConnect(TCP_PORT)) return null
            }
            "৫৫৫৫ পোর্টে সংযোগ হয়নি। ফোনে 'ডিবাগিং অনুমতি' দেখালে Allow দিন"
        } catch (e: Exception) { "ত্রুটি: ${e.message}" }
    }

    /** Connection ache kina dekhe; na thakle 5555 -> Wireless krome chesta kore. null = ready */
    fun ensure(ctx: Context): String? {
        if (isConnected) {
            if (alive()) return null
            try { disconnect() } catch (e: Exception) { }
        }
        val tcp = ctx.getSharedPreferences("cfg", Context.MODE_PRIVATE).getBoolean("tcpip", false)
        if (tcp && tryConnect(TCP_PORT)) return null
        if (connectWireless(ctx)) {
            // Reboot-er por 5555 mode abar "arm" kori
            if (tcp) { enableTcpip(); if (!isConnected) connectWireless(ctx) }
            return if (isConnected) null else "সংযোগ বিচ্ছিন্ন হয়ে গেছে, পরের চেকে আবার চেষ্টা হবে"
        }
        return if (tcp) "৫৫৫৫ পোর্ট বন্ধ। Wi-Fi-তে সংযুক্ত হয়ে Wireless debugging চালু করুন"
        else "Wireless debugging-এ সংযোগ হয়নি (চালু ও পেয়ার করা আছে কি?)"
    }

    /** @return adb output (e.g. "Success"). onPct: 0..100, shesh-e -1 (ogonito) */
    fun install(apk: File, onPct: (Int) -> Unit = {}): String {
        val total = apk.length()
        val s = openStream("exec:cmd package install -r -S $total")
        val o = s.openOutputStream()
        apk.inputStream().use { i ->
            val buf = ByteArray(64 * 1024)
            var done = 0L
            var last = -1
            var n = i.read(buf)
            while (n >= 0) {
                o.write(buf, 0, n)
                done += n
                val pct = if (total > 0) (done * 100 / total).toInt() else 0
                if (pct != last) { last = pct; onPct(pct) }
                n = i.read(buf)
            }
        }
        o.flush()
        onPct(-1)
        val out = s.openInputStream().bufferedReader().readText()
        s.close()
        return out
    }

    companion object {
        const val TCP_PORT = 5555
        @Volatile private var inst: Adb? = null
        fun get(ctx: Context): Adb = inst ?: synchronized(this) {
            inst ?: Adb(ctx.applicationContext).also { inst = it }
        }
    }
}
