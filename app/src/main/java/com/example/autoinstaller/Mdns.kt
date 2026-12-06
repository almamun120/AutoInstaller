package com.example.autoinstaller

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Wireless debugging-er pairing/connect port auto-discovery (mDNS) */
object Mdns {
    fun find(ctx: Context, type: String, timeoutMs: Long): Int? {
        val nsd = ctx.getSystemService(NsdManager::class.java)
        val latch = CountDownLatch(1)
        var port: Int? = null
        val res = object : NsdManager.ResolveListener {
            override fun onResolveFailed(s: NsdServiceInfo, e: Int) {}
            override fun onServiceResolved(s: NsdServiceInfo) { port = s.port; latch.countDown() }
        }
        val disc = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onStartDiscoveryFailed(t: String, e: Int) { latch.countDown() }
            override fun onStopDiscoveryFailed(t: String, e: Int) {}
            override fun onServiceLost(s: NsdServiceInfo) {}
            override fun onServiceFound(s: NsdServiceInfo) { nsd.resolveService(s, res) }
        }
        nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, disc)
        latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        try { nsd.stopServiceDiscovery(disc) } catch (_: Exception) {}
        return port
    }
}
