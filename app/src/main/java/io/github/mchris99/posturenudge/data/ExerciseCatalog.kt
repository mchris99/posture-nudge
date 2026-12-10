package io.github.mchris99.posturenudge.data

import android.content.Context
import io.github.mchris99.posturenudge.domain.Catalog
import io.github.mchris99.posturenudge.domain.CatalogParser

/** The bundled, offline exercise catalog (assets/exercises.json), loaded once. */
object ExerciseCatalog {
    @Volatile private var cached: Catalog? = null

    fun load(context: Context): Catalog = cached ?: synchronized(this) {
        cached ?: runCatching {
            context.applicationContext.assets.open("exercises.json").bufferedReader().use { CatalogParser.parse(it.readText()) }
        }.getOrElse { Catalog(emptyList(), emptyList()) }.also { cached = it }
    }
}
