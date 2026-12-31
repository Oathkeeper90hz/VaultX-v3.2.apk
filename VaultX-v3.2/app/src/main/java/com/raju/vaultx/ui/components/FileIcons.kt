package com.raju.vaultx.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.raju.vaultx.data.db.CustomIconEntity
import com.raju.vaultx.data.fs.FileItem
import com.raju.vaultx.data.prefs.IconPackStyle
import com.raju.vaultx.service.media.AudioArtRequest
import com.raju.vaultx.service.media.VaultThumbRequest
import com.raju.vaultx.ui.theme.LocalVxColors
import java.io.File
import java.util.Locale

data class CustomGlyphOption(
    val key: String,
    val label: String,
    val vector: ImageVector
)

val CUSTOM_GLYPH_OPTIONS = listOf(
    CustomGlyphOption("folder", "Folder", Icons.Filled.Folder),
    CustomGlyphOption("star", "Star", Icons.Filled.Star),
    CustomGlyphOption("heart", "Heart", Icons.Filled.Favorite),
    CustomGlyphOption("lock", "Lock", Icons.Filled.Lock),
    CustomGlyphOption("camera", "Camera", Icons.Filled.CameraAlt),
    CustomGlyphOption("video", "Video", Icons.Filled.Movie),
    CustomGlyphOption("music", "Music", Icons.Filled.MusicNote),
    CustomGlyphOption("code", "Code", Icons.Filled.Code),
    CustomGlyphOption("game", "Game", Icons.Filled.SportsEsports),
    CustomGlyphOption("book", "Book", Icons.Filled.Book),
    CustomGlyphOption("work", "Work", Icons.Filled.Work),
    CustomGlyphOption("doc", "Doc", Icons.Filled.Description),
    CustomGlyphOption("download", "Download", Icons.Filled.Download),
    CustomGlyphOption("archive", "Archive", Icons.Filled.Archive),
    CustomGlyphOption("android", "App", Icons.Filled.Android)
)

val CUSTOM_TINT_SWATCHES = listOf(
    0xFFF0B43CL,
    0xFF38BDF8L,
    0xFF14B8A6L,
    0xFF22C55EL,
    0xFFEF4444L,
    0xFFA855F7L,
    0xFFF97316L,
    0xFFEC4899L,
    0xFF6366F1L,
    0xFF64748BL
)

fun glyphVectorForKey(key: String): ImageVector =
    CUSTOM_GLYPH_OPTIONS.firstOrNull { it.key == key }?.vector ?: Icons.Filled.Folder

private data class FolderIdentity(
    val badge: ImageVector?,
    val accentColor: Color
)

/**
 * Dynamic folder icon recognition — makes DCIM, Camera, Pictures, Videos, Music, Downloads,
 * Documents, WhatsApp, Telegram, Android, ShareGuru, Recordings, Podcasts instantly catchy!
 */
private fun resolveFolderIdentity(name: String, defaultGold: Color): FolderIdentity {
    val n = name.lowercase(Locale.US)
    return when {
        n == "dcim" || n.contains("camera") -> FolderIdentity(Icons.Filled.CameraAlt, Color(0xFF8B5CF6))
        n.contains("screenshot") || n == "pictures" || n == "photos" -> FolderIdentity(Icons.Filled.PhotoLibrary, Color(0xFFEC4899))
        n == "movies" || n == "videos" || n.contains("video") -> FolderIdentity(Icons.Filled.Movie, Color(0xFFEF4444))
        n == "music" || n == "audio" || n.contains("record") || n == "ringtones" || n == "podcasts" || n == "alarms" -> FolderIdentity(Icons.Filled.MusicNote, Color(0xFF22C55E))
        n == "download" || n == "downloads" -> FolderIdentity(Icons.Filled.Download, Color(0xFF06B6D4))
        n == "documents" || n == "docs" || n.contains("pdf") -> FolderIdentity(Icons.Filled.Description, Color(0xFF3B82F6))
        n.contains("whatsapp") -> FolderIdentity(Icons.Filled.Forum, Color(0xFF16A34A))
        n.contains("telegram") -> FolderIdentity(Icons.Filled.Send, Color(0xFF0EA5E9))
        n.contains("instagram") -> FolderIdentity(Icons.Filled.Camera, Color(0xFFE11D48))
        n == "android" || n.contains("apk") -> FolderIdentity(Icons.Filled.Android, Color(0xFF84CC16))
        n.contains("bluetooth") || n.contains("share") -> FolderIdentity(Icons.Filled.Share, Color(0xFF6366F1))
        n.contains("backup") || n.contains("zip") || n.contains("archive") -> FolderIdentity(Icons.Filled.Archive, Color(0xFFF97316))
        else -> FolderIdentity(null, defaultGold)
    }
}

@Composable
fun FileThumbnailOrIcon(
    item: FileItem,
    iconPack: IconPackStyle,
    customIcon: CustomIconEntity?,
    size: Dp = 48.dp
) {
    val vx = LocalVxColors.current
    val context = LocalContext.current

    // 1. Per-item custom icon override
    if (customIcon != null) {
        val tint = Color(customIcon.tintArgb)
        Box(
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(12.dp))
                .background(tint.copy(alpha = 0.22f))
                .border(1.dp, tint.copy(alpha = 0.5f), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = glyphVectorForKey(customIcon.glyphKey),
                contentDescription = item.name,
                tint = tint,
                modifier = Modifier.size(size * 0.60f)
            )
        }
        return
    }

    // 2. Real Cached Thumbnail for Images & Videos
    if (!item.isDirectory && (item.isImage || item.isVideo)) {
        val request = remember(item.path, item.vaultBlobPath, item.isVaultEncrypted) {
            if (item.vaultBlobPath != null) {
                ImageRequest.Builder(context)
                    .data(VaultThumbRequest(item.vaultBlobPath, item.isVaultEncrypted, item.isVideo))
                    .diskCachePolicy(CachePolicy.DISABLED)
                    .memoryCachePolicy(CachePolicy.ENABLED)
                    .size(160)
                    .build()
            } else {
                ImageRequest.Builder(context)
                    .data(File(item.path))
                    .size(160)
                    .build()
            }
        }
        Box(
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(9.dp))
                .background(Color(0xFF202630)),
            contentAlignment = Alignment.Center
        ) {
            AsyncImage(
                model = request,
                contentDescription = item.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (item.isVideo) {
                Icon(
                    imageVector = Icons.Filled.PlayCircle,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.9f),
                    modifier = Modifier.size(size * 0.44f)
                )
            }
        }
        return
    }

    // 3. Embedded Song Cover Art Thumbnail for Audio
    if (!item.isDirectory && item.isAudio) {
        val artReq = remember(item.path, item.vaultBlobPath, item.isVaultEncrypted) {
            ImageRequest.Builder(context)
                .data(AudioArtRequest(item.path, item.vaultBlobPath, item.isVaultEncrypted))
                .diskCachePolicy(if (item.vaultBlobPath != null) CachePolicy.DISABLED else CachePolicy.ENABLED)
                .memoryCachePolicy(CachePolicy.ENABLED)
                .size(160)
                .build()
        }
        Box(
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF173626)),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Filled.MusicNote, contentDescription = item.name, tint = Color(0xFF4ADE80), modifier = Modifier.size(size * 0.56f))
            AsyncImage(model = artReq, contentDescription = item.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        return
    }

    // 4. Catchy Dynamic Folder Icons styled unmistakably per Icon Pack!
    if (item.isDirectory) {
        val identity = resolveFolderIdentity(item.name, vx.folderClassicGold)
        when (iconPack) {
            IconPackStyle.CLASSIC_GOLDEN -> {
                // Classic Golden File Manager+ folder with high-contrast colored mini-badge circle!
                Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.Folder,
                        contentDescription = item.name,
                        tint = vx.folderClassicGold,
                        modifier = Modifier.size(size * 0.96f)
                    )
                    if (identity.badge != null) {
                        Box(
                            modifier = Modifier
                                .padding(top = 5.dp)
                                .size(size * 0.44f)
                                .clip(CircleShape)
                                .background(identity.accentColor),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = identity.badge,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(size * 0.28f)
                            )
                        }
                    }
                }
            }

            IconPackStyle.MODERN_FLAT -> {
                // Sleek Modern Material rounded-square card with bold tinted center glyph
                val bgTint = if (identity.badge != null) identity.accentColor else Color(0xFF0284C7)
                Box(
                    modifier = Modifier
                        .size(size)
                        .clip(RoundedCornerShape(13.dp))
                        .background(bgTint.copy(alpha = 0.20f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = identity.badge ?: Icons.Filled.Folder,
                        contentDescription = item.name,
                        tint = bgTint,
                        modifier = Modifier.size(size * 0.58f)
                    )
                }
            }

            IconPackStyle.MINIMAL_OUTLINE -> {
                // Crisp outline stroke aesthetic
                val strokeColor = if (identity.badge != null) identity.accentColor else (if (vx.isDark) Color(0xFFCBD5E1) else Color(0xFF475569))
                Box(
                    modifier = Modifier
                        .size(size)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.6.dp, strokeColor, RoundedCornerShape(12.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = identity.badge ?: Icons.Filled.FolderOpen,
                        contentDescription = item.name,
                        tint = strokeColor,
                        modifier = Modifier.size(size * 0.56f)
                    )
                }
            }

            IconPackStyle.VIBRANT_COLOR -> {
                // Rich vivid gradient-filled solid folder tiles!
                val base = identity.accentColor
                Box(
                    modifier = Modifier
                        .size(size)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            Brush.linearGradient(listOf(base, base.copy(alpha = 0.72f)))
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = identity.badge ?: Icons.Filled.Folder,
                        contentDescription = item.name,
                        tint = Color.White,
                        modifier = Modifier.size(size * 0.58f)
                    )
                }
            }
        }
        return
    }

    // 5. Typed File Icons — also visibly adapt to all 4 Icon Packs!
    val (fileVector, baseTint) = when {
        item.isPdf -> Icons.Filled.PictureAsPdf to Color(0xFFEF4444)
        item.isApk -> Icons.Filled.Android to Color(0xFF22C55E)
        item.isArchive -> Icons.Filled.Archive to Color(0xFFF59E0B)
        item.isTextEditable -> Icons.Filled.Description to Color(0xFF38BDF8)
        else -> Icons.AutoMirrored.Filled.InsertDriveFile to Color(0xFF94A3B8)
    }

    when (iconPack) {
        IconPackStyle.CLASSIC_GOLDEN -> {
            Box(
                modifier = Modifier
                    .size(size)
                    .clip(RoundedCornerShape(10.dp))
                    .background(baseTint.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(fileVector, contentDescription = item.name, tint = baseTint, modifier = Modifier.size(size * 0.60f))
            }
        }
        IconPackStyle.MODERN_FLAT -> {
            Box(
                modifier = Modifier
                    .size(size)
                    .clip(CircleShape)
                    .background(baseTint.copy(alpha = 0.22f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(fileVector, contentDescription = item.name, tint = baseTint, modifier = Modifier.size(size * 0.56f))
            }
        }
        IconPackStyle.MINIMAL_OUTLINE -> {
            val outline = if (vx.isDark) Color(0xFFCBD5E1) else Color(0xFF475569)
            Box(
                modifier = Modifier
                    .size(size)
                    .clip(RoundedCornerShape(10.dp))
                    .border(1.5.dp, outline.copy(alpha = 0.7f), RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(fileVector, contentDescription = item.name, tint = outline, modifier = Modifier.size(size * 0.56f))
            }
        }
        IconPackStyle.VIBRANT_COLOR -> {
            Box(
                modifier = Modifier
                    .size(size)
                    .clip(RoundedCornerShape(13.dp))
                    .background(Brush.linearGradient(listOf(baseTint, baseTint.copy(alpha = 0.75f)))),
                contentAlignment = Alignment.Center
            ) {
                Icon(fileVector, contentDescription = item.name, tint = Color.White, modifier = Modifier.size(size * 0.58f))
            }
        }
    }
}
