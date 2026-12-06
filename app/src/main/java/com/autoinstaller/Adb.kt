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

/** Phone-er nijer Wireless Debugging-e connect kore APK install kore. */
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

    /** @return adb output (e.g. "Success") */
    fun install(apk: File, port: Int): String {
        if (!isConnected) connect("127.0.0.1", port)
        val s = openStream("exec:cmd package install -r -S ${apk.length()}")
        val o = s.openOutputStream()
        apk.inputStream().use { it.copyTo(o) }
        o.flush()
        val out = s.openInputStream().bufferedReader().readText()
        s.close()
        return out
    }

    /** Shell command chalay (exec), output ferot dey */
    fun run(cmd: String): String {
        val s = openStream("exec:$cmd")
        val out = s.openInputStream().bufferedReader().readText()
        s.close()
        return out
    }

    companion object {
        @Volatile private var inst: Adb? = null
        fun get(ctx: Context): Adb = inst ?: synchronized(this) {
            inst ?: Adb(ctx.applicationContext).also { inst = it }
        }
    }
}
