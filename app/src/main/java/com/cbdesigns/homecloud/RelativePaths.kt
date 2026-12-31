package com.cbdesigns.homecloud

internal fun validFolder(path: String): Boolean = path.isEmpty() ||
    (path.toByteArray().size <= 1024 && path.count { it == '/' } < 16 && path.split('/').all(::validRestoreName))

internal fun validRelative(name: String) = !name.startsWith("/") &&
    validFolder(name.substringBeforeLast('/', "")) && validRestoreName(name.substringAfterLast('/'))

internal fun relativeFile(folder: String, leaf: String): String {
    if (!validRestoreName(leaf) || !validFolder(folder)) throw PairProblem("Unsupported file or folder name.")
    return if (folder.isEmpty()) leaf else "$folder/$leaf"
}

internal fun restoreFolder(files: List<Entry>): String {
    val folder = files.first().name.substringBeforeLast('/', "")
    if (files.any { !validRelative(it.name) || it.name.substringBeforeLast('/', "") != folder })
        throw PairProblem("Choose files from a single folder.")
    return folder
}

internal data class FolderPage(val allowed: Boolean, val children: List<String>, val total: Int)

internal fun destinationPath(root: String, path: String) = if (path.isEmpty()) root else "$root/$path"
