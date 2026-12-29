package com.cbdesigns.homecloud

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal data class QueuedFile(val name: String, val size: Long, val version: String,
    val uncertain: Boolean = false)

internal data class RestoreQueue(val owner: String, val destination: String, val target: String,
    val files: List<QueuedFile>) {
    fun verifyOwner(identity: String, folder: String) {
        if (identity != owner || folder != destination)
            throw PairProblem("This restore belongs to another pairing or destination.")
    }

    fun compare(live: List<Entry>): RecoveryReview {
        val byName = live.associateBy { it.name }
        val missing = mutableListOf<String>()
        val changed = hashSetOf<String>()
        val uncertain = hashSetOf<String>()
        val found = files.mapNotNull { original ->
            val file = byName[original.name]
            if (file == null) missing.add(original.name)
            else {
                if (original.version != file.version || original.size != file.size) changed.add(file.name)
                if (original.uncertain) uncertain.add(file.name)
            }
            file
        }
        return RecoveryReview(found, missing, changed, uncertain)
    }
}

internal data class RecoveryReview(val files: List<Entry>, val missing: List<String>,
    val changed: Set<String>, val uncertain: Set<String>) {
    val excluded get() = changed + uncertain
}

// A single, private manifest. Fixed-size progress markers avoid rewriting the whole
// file list for every photo. A crash during final publication needs human review.
internal class RestoreJournal(private val directory: File) {
    private val path = File(directory, "restore-v1")
    private val temp = File(directory, "restore-v1.tmp")
    private val magic = 0x48435231
    private val waiting = 0
    private val publishing = 1
    private val complete = 2

    fun discard() {
        for (file in listOf(temp, path)) {
            if (file.exists() && !file.delete()) throw IOException("Cannot clear restore queue")
        }
    }

    fun read(): RestoreQueue? {
        if (!path.exists()) return null
        val queue = RandomAccessFile(path, "r").use { input ->
            check(input.readInt() == magic)
            val owner = input.readUTF()
            val destination = input.readUTF()
            val target = input.readUTF()
            val count = input.readInt()
            check(count >= 0 && count.toLong() <= input.length() / 13)
            val files = mutableListOf<QueuedFile>()
            repeat(count) {
                val status = input.readUnsignedByte()
                val name = input.readUTF()
                val size = input.readLong()
                val version = input.readUTF()
                check(status in waiting..complete && size >= 0 && validRestoreName(name))
                if (status != complete) files.add(QueuedFile(name, size, version, status == publishing))
            }
            check(input.filePointer == input.length())
            RestoreQueue(owner, destination, target, files)
        }
        if (queue.files.isEmpty()) { discard(); return null }
        return queue
    }

    // Keep unchecked, missing and uncertain originals queued until explicitly discarded.
    fun begin(owner: String, destination: String, target: String, plan: RestorePlan,
        previous: RestoreQueue?): Marks {
        val existing = read()
        if (existing != previous) throw PairProblem("The restore list changed. Review it again.")
        previous?.verifyOwner(owner, destination)
        val entries = previous?.files.orEmpty().associateByTo(linkedMapOf()) { it.name }
        for (file in plan.files) {
            if (previous != null) check(file.name in entries)
            if (file.name in plan.skips) entries.remove(file.name)
            else entries[file.name] = QueuedFile(file.name, file.size, file.version, entries[file.name]?.uncertain == true)
        }
        val offsets = hashMapOf<String, Long>()
        try {
            RandomAccessFile(temp, "rw").use { out ->
                out.setLength(0)
                out.writeInt(magic)
                out.writeUTF(owner)
                out.writeUTF(destination)
                out.writeUTF(target)
                out.writeInt(entries.size)
                for (file in entries.values) {
                    offsets[file.name] = out.filePointer
                    out.writeByte(if (file.uncertain) publishing else waiting)
                    out.writeUTF(file.name)
                    out.writeLong(file.size)
                    out.writeUTF(file.version)
                }
                out.fd.sync()
            }
            Files.move(temp.toPath(), path.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { temp.delete() }
        return Marks(offsets)
    }

    inner class Marks(private val offsets: Map<String, Long>) {
        private fun mark(name: String, status: Int) {
            RandomAccessFile(path, "rw").use { file ->
                file.seek(offsets.getValue(name))
                file.writeByte(status)
                file.fd.sync()
            }
        }
        fun beforePublish(name: String) = mark(name, publishing)
        fun saved(name: String) = mark(name, complete)
    }
}
