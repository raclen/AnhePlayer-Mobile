package com.dd3boh.outertune.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import coil3.compose.AsyncImage
import com.dd3boh.outertune.R
import com.dd3boh.outertune.utils.LocalArtworkVersions

@Composable
fun CoverImage(
    model: Any?,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    contentScale: ContentScale = ContentScale.Fit,
) {
    val defaultCover = painterResource(R.drawable.default_album_cover)
    val resolvedModel = LocalArtworkVersions.rememberResolvedModel(model)
    AsyncImage(
        model = resolvedModel,
        contentDescription = contentDescription,
        modifier = modifier,
        contentScale = contentScale,
        fallback = defaultCover,
        error = defaultCover,
    )
}
