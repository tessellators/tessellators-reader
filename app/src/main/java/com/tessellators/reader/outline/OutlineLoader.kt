package com.tessellators.reader.outline

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

/** Asks the isolated [OutlineService] for the outline, the in-document links and the images of a file. */
class OutlineLoader(private val context: Context) {

    /** Calls back on the main thread as soon as the outline and the links are known, then returns the images. */
    suspend fun load(
        file: ParcelFileDescriptor,
        onOutline: (List<OutlineItem>) -> Unit,
        onLinks: (List<PageLink>) -> Unit,
    ): List<PageImage> {
        val result = CompletableDeferred<List<PageImage>>()
        val replies = Messenger(Handler(Looper.getMainLooper()) {
            when {
                result.isCompleted -> Unit // timed out or closed
                it.what == OutlineService.WHAT_OUTLINE -> onOutline(readOutline(it.data))
                it.what == OutlineService.WHAT_LINKS -> onLinks(readLinks(it.data))
                else -> result.complete(readImages(it.data))
            }
            true
        })
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                val request = Message.obtain().apply {
                    data = Bundle().apply { putParcelable(OutlineService.KEY_FILE, file) }
                    replyTo = replies
                }
                try {
                    Messenger(service).send(request)
                } catch (_: RemoteException) {
                    result.complete(emptyList())
                }
            }

            override fun onServiceDisconnected(name: ComponentName) {
                result.complete(emptyList())
            }

            override fun onNullBinding(name: ComponentName) {
                result.complete(emptyList())
            }
        }
        return try {
            val bound = context.bindIsolatedService(
                Intent(context, OutlineService::class.java), Context.BIND_AUTO_CREATE,
                "o" + UUID.randomUUID().toString().replace("-", ""), context.mainExecutor, connection,
            )
            if (bound) withTimeoutOrNull(TIMEOUT_MS) { result.await() }.orEmpty() else emptyList()
        } finally {
            result.cancel()
            context.unbindService(connection)
            file.close()
        }
    }

    private fun readLinks(data: Bundle): List<PageLink> {
        val pages = data.getIntArray(OutlineService.KEY_PAGES) ?: return emptyList()
        val targets = data.getIntArray(OutlineService.KEY_TARGETS) ?: return emptyList()
        val areas = data.getFloatArray(OutlineService.KEY_AREAS) ?: return emptyList()
        if (targets.size != pages.size || areas.size != pages.size * 5) return emptyList()
        return pages.indices.map { PageLink(pages[it], areas.slice(it * 5 until it * 5 + 4), targets[it], areas[it * 5 + 4]) }
    }

    private fun readImages(data: Bundle): List<PageImage> {
        val pages = data.getIntArray(OutlineService.KEY_PAGES) ?: return emptyList()
        val areas = data.getFloatArray(OutlineService.KEY_AREAS) ?: return emptyList()
        if (areas.size != pages.size * 4) return emptyList()
        return pages.indices.map { PageImage(pages[it], areas.slice(it * 4 until it * 4 + 4)) }
    }

    private fun readOutline(data: Bundle): List<OutlineItem> {
        val titles = data.getStringArray(OutlineService.KEY_TITLES) ?: return emptyList()
        val levels = data.getIntArray(OutlineService.KEY_LEVELS) ?: return emptyList()
        val pages = data.getIntArray(OutlineService.KEY_PAGES) ?: return emptyList()
        if (levels.size != titles.size || pages.size != titles.size) return emptyList()
        return titles.indices.map { OutlineItem(titles[it], levels[it], pages[it]) }
    }

    private companion object {
        const val TIMEOUT_MS = 30_000L
    }
}
