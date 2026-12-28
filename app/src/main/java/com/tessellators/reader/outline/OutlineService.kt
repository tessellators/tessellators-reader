package com.tessellators.reader.outline

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.RemoteException
import androidx.core.os.BundleCompat

/**
 * Parses outlines, links and image places in an isolated process: no permissions, no network, no app storage. It only sees
 * the one file descriptor it is handed, so a malicious PDF has nothing to reach.
 */
class OutlineService : Service() {
    private val thread = HandlerThread("outline")

    override fun onBind(intent: Intent): IBinder {
        thread.start()
        return Messenger(Handler(thread.looper, ::handle)).binder
    }

    /** Also ends a file that keeps the parser busy. Every file has a process of its own. */
    override fun onDestroy() = Process.killProcess(Process.myPid())

    private fun handle(message: Message): Boolean {
        val fd = BundleCompat.getParcelable(message.data, KEY_FILE, ParcelFileDescriptor::class.java) ?: return true
        fd.use {
            val parser = PdfOutlineParser(FileSource(it))
            // Three replies, so that a file with many links or images does not delay its contents.
            reply(message.replyTo, WHAT_OUTLINE, outline(parser.parse()))
            reply(message.replyTo, WHAT_LINKS, links(parser.links()))
            reply(message.replyTo, WHAT_IMAGES, images(parser.images()))
        }
        return true
    }

    private fun outline(items: List<OutlineItem>): Bundle {
        // Binder messages are limited to 1 MB; the parser caps items and title length, this caps the sum.
        var budget = MAX_CHARS
        val sent = items.takeWhile { budget -= it.title.length; budget >= 0 }
        return Bundle().apply {
            putStringArray(KEY_TITLES, Array(sent.size) { sent[it].title })
            putIntArray(KEY_LEVELS, IntArray(sent.size) { sent[it].level })
            putIntArray(KEY_PAGES, IntArray(sent.size) { sent[it].page })
        }
    }

    private fun links(links: List<PageLink>) = Bundle().apply {
        putIntArray(KEY_PAGES, IntArray(links.size) { links[it].page })
        putIntArray(KEY_TARGETS, IntArray(links.size) { links[it].target })
        putFloatArray(KEY_AREAS, FloatArray(links.size * 5) { i ->
            val link = links[i / 5]
            if (i % 5 < 4) link.area[i % 5] else link.targetY
        })
    }

    private fun images(images: List<PageImage>) = Bundle().apply {
        putIntArray(KEY_PAGES, IntArray(images.size) { images[it].page })
        putFloatArray(KEY_AREAS, FloatArray(images.size * 4) { i -> images[i / 4].area[i % 4] })
    }

    private fun reply(to: Messenger?, what: Int, content: Bundle) {
        try {
            to?.send(Message.obtain(null, what).apply { data = content })
        } catch (_: RemoteException) {
            // The reader was closed in the meantime.
        }
    }

    companion object {
        const val KEY_FILE = "file"
        const val KEY_TITLES = "titles"
        const val KEY_LEVELS = "levels"
        const val KEY_PAGES = "pages"
        const val KEY_TARGETS = "targets"
        /** Links: five numbers each, the area and the height to go to on the target page. Images: the area only. */
        const val KEY_AREAS = "areas"
        const val WHAT_OUTLINE = 1
        const val WHAT_LINKS = 2
        const val WHAT_IMAGES = 3
        private const val MAX_CHARS = 200_000
    }
}
