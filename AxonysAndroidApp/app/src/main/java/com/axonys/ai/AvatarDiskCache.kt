package com.axonys.ai

import java.io.File

/**
 * Cache disque durable de l'image d'avatar généré (Phase 1) : sans lui,
 * l'avatar choisi ne survivait ni au redémarrage ni au hors ligne (les
 * octets n'existaient qu'en mémoire après un appel réseau). Le nom de
 * fichier est lié au compte (même condensat que les caches de
 * préférences) et à l'artefact : un autre compte ne peut jamais lire
 * l'image du compte précédent. Sans propriétaire connu : aucun cache.
 */
internal const val AVATAR_CACHE_DIR_NAME = "avatar_cache"

/** Même borne que le stockage serveur des artefacts avatar. */
internal const val AVATAR_CACHE_MAX_BYTES = 1_500_000L

internal fun avatarCacheFileName(ownerId: String?, artifactId: String): String? {
    val cleanArtifact = artifactId.trim().takeIf { it.isNotBlank() } ?: return null
    val bound = accountBoundCacheKey("avatar_img_v1", ownerId) ?: return null
    val safe = cleanArtifact.replace(Regex("[^A-Za-z0-9_-]"), "_").take(64)
    if (safe.isBlank()) return null
    return "${bound}_$safe.bin"
}

internal fun readAvatarCache(dir: File, ownerId: String?, artifactId: String): ByteArray? {
    val name = avatarCacheFileName(ownerId, artifactId) ?: return null
    val file = File(dir, name)
    if (!file.isFile) return null
    val length = file.length()
    if (length <= 0L || length > AVATAR_CACHE_MAX_BYTES) return null
    return runCatching { file.readBytes() }.getOrNull()
        ?.takeIf { it.isNotEmpty() && it.size.toLong() <= AVATAR_CACHE_MAX_BYTES }
}

internal fun writeAvatarCache(
    dir: File,
    ownerId: String?,
    artifactId: String,
    bytes: ByteArray
): Boolean {
    if (bytes.isEmpty() || bytes.size.toLong() > AVATAR_CACHE_MAX_BYTES) return false
    val name = avatarCacheFileName(ownerId, artifactId) ?: return false
    return runCatching {
        dir.mkdirs()
        val target = File(dir, name)
        val tmp = File(dir, "$name.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            target.writeBytes(bytes)
            tmp.delete()
        }
        target.isFile
    }.getOrDefault(false)
}
