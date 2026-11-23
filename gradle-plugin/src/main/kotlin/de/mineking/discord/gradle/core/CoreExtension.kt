package de.mineking.discord.gradle.core

import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.Property
import javax.inject.Inject

/** Optional compiler conveniences for core. */
abstract class CoreExtension @Inject constructor(objects: ObjectFactory) {
    /** Enable state-property .ref rewriting. Does not change the core runtime API. */
    val stateReferences: Property<Boolean> = objects.property(Boolean::class.java).convention(false)
}
