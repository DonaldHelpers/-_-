package com.monoplayer.domain

data class Release(val version: Int, val apkUrl: String, val notes: String) {
    companion object {
        /** Релиз новее установленной версии; тег имеет вид "v12". */
        fun newer(tag: String, apkUrl: String?, notes: String, installed: Int): Release? {
            val version = tag.removePrefix("v").toIntOrNull() ?: return null
            if (version <= installed || apkUrl == null) return null
            return Release(version, apkUrl, notes.trim())
        }
    }
}
