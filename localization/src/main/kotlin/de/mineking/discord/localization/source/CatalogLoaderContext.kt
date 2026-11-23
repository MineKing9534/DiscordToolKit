package de.mineking.discord.localization.source

import java.nio.file.Path
import java.util.Collections

/** Source configuration with immutable snapshots of loader-specific options and declared input paths. */
class CatalogLoaderContext(
    val directory: Path? = null,
    options: Map<String, String> = emptyMap(),
    inputs: List<Path> = emptyList(),
) {
    val options: Map<String, String> = Collections.unmodifiableMap(LinkedHashMap(options))
    /** Additional files declared by the build, separate from [directory]. Empty unless explicitly supplied. */
    val inputs: List<Path> = Collections.unmodifiableList(ArrayList(inputs))
}
