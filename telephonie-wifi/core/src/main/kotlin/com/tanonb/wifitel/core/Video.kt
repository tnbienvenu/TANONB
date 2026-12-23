package com.tanonb.wifitel.core

import java.nio.ByteBuffer

/**
 * La vidéo est une suite d'images JPEG. Chaque image est découpée en fragments qui tiennent
 * dans un paquet Wi-Fi ; une image incomplète est simplement abandonnée.
 */
object VideoFragments {
    const val CHUNK = 1_100
    const val MAX_FRAME = 90_000
    private const val HEADER = 8

    fun split(frameId: Int, image: ByteArray): List<ByteArray> {
        if (image.isEmpty() || image.size > MAX_FRAME) return emptyList()
        val count = (image.size + CHUNK - 1) / CHUNK
        return List(count) { i ->
            val from = i * CHUNK
            val size = minOf(CHUNK, image.size - from)
            ByteBuffer.allocate(HEADER + size)
                .putInt(frameId).putShort(i.toShort()).putShort(count.toShort())
                .put(image, from, size)
                .array()
        }
    }

    class Assembler {
        private var frameId = -1
        private var parts = arrayOfNulls<ByteArray>(0)
        private var missing = 0

        /** Renvoie l'image quand son dernier fragment arrive. */
        fun add(data: ByteArray, offset: Int = 0): ByteArray? {
            if (data.size - offset <= HEADER) return null
            val header = ByteBuffer.wrap(data, offset, HEADER)
            val id = header.int
            val index = header.short.toInt()
            val count = header.short.toInt()
            if (count !in 1..(MAX_FRAME / CHUNK + 1) || index !in 0 until count) return null
            if (id < frameId) return null
            if (id > frameId) {
                frameId = id
                parts = arrayOfNulls(count)
                missing = count
            }
            if (count != parts.size || parts[index] != null) return null
            parts[index] = data.copyOfRange(offset + HEADER, data.size)
            if (--missing > 0) return null
            val image = ByteArray(parts.sumOf { it!!.size })
            var at = 0
            for (part in parts) {
                part!!.copyInto(image, at)
                at += part.size
            }
            return image
        }
    }
}
