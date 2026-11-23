package de.mineking.discord.menu.state

import de.mineking.discord.menu.DeclarationScope
import kotlinx.serialization.serializer
import kotlin.properties.PropertyDelegateProvider

/** Declares a slot immediately using the explicit key in the current scope. */
inline fun <reified T> DeclarationScope.state(key: String, initial: T): MutableState<T> =
    stateWithSerializer(key, serializer()) { initial }

/** Declares a slot when delegated, using the property name as its key. Renaming the property changes its identity. */
inline fun <reified T> DeclarationScope.state(initial: T): PropertyDelegateProvider<Any?, MutableState<T>> {
    val stateSerializer = serializer<T>()
    return PropertyDelegateProvider { _, property ->
        stateWithSerializer(property.name, stateSerializer) { initial }
    }
}

/** Evaluates initial only when this scoped key is absent from the current snapshot. */
inline fun <reified T> DeclarationScope.state(key: String, noinline initial: () -> T): MutableState<T> =
    stateWithSerializer(key, serializer(), initial)

/** Infers the key from the delegated property and evaluates initial only when that scoped key is absent. */
inline fun <reified T> DeclarationScope.state(noinline initial: () -> T): PropertyDelegateProvider<Any?, MutableState<T>> {
    val stateSerializer = serializer<T>()
    return PropertyDelegateProvider { _, property ->
        stateWithSerializer(property.name, stateSerializer, initial)
    }
}
