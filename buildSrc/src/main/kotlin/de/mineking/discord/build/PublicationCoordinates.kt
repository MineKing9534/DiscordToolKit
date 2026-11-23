package de.mineking.discord.build

import org.gradle.api.Project

/** Stable artifact identity shared by publication and workspace dependency resolution. */
fun Project.pathArtifactId(): String = path.trim(':').replace(':', '-').ifEmpty { name }
