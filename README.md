# DiscordToolKit

A Kotlin/JVM toolkit for building Discord bots with [JDA](https://github.com/discord-jda/JDA). It provides Kotlin DSLs for commands, interactive menus, and localization, with optional Gradle and compiler support.

## Contents

- [Features](#features)
- [Requirements](#requirements)
- [Installation](#installation)
- [Your first command](#your-first-command)
- [Command options](#command-options)
- [Menus, state, and interactive components](#menus-state-and-interactive-components)
  - [Persistent state and size limits](#persistent-state-and-size-limits)
  - [Memory and remember](#memory-and-remember)
  - [Menu lifecycle and renderOnly](#menu-lifecycle-and-renderonly)
  - [Implicit state keys](#implicit-state-keys)
  - [State references](#state-references)
  - [Parameterized actions](#parameterized-actions)
- [Submenus](#submenus)
- [Localization](#localization)
- [Project layout](#project-layout)
- [Building and checking](#building-and-checking)

## Features

- Slash commands, subcommands, and user/message context commands.
- Typed command options, autocomplete, and command synchronization.
- Interactive message menus and modals with state and actions.
- Reusable UI helpers, including toggles, checkboxes, and selects.
- YAML translation catalogs, ICU MessageFormat support, and KSP-generated bundle accessors.
- Application emoji registration and Markdown helpers.
- Coroutine-based interaction handling.

## Requirements

The current source tree targets:

| Component | Version |
| --- | --- |
| JVM toolchain | Java 21 |
| Kotlin | 2.4.21 |
| JDA | 6.5.0 |
| Gradle wrapper | 9.6.0 |

See [`gradle/libs.versions.toml`](gradle/libs.versions.toml) for dependency versions.

To run a bot, create an application and bot in the [Discord Developer Portal](https://discord.com/developers/applications), then install it in a test server with the `bot` and `applications.commands` scopes and the permissions your features need.

> [!WARNING]
> Keep your bot token private. Supply it through an environment variable or a secret manager; never commit it to source control.

## Installation

The library group is `dev.mineking.discord.toolkit`. This checkout uses version `2.0.0-SNAPSHOT`; that version string alone does **not** mean a snapshot is available from Maven Central. Use a version available in your configured repository, or build and publish locally from source.

For a consuming project's `build.gradle.kts`:

```kotlin
plugins {
    kotlin("jvm") version "2.4.21"
}

repositories {
    mavenCentral()
}

val toolkitVersion = "<available-toolkit-version>"

dependencies {
    implementation("dev.mineking.discord.toolkit:extensions:$toolkitVersion")
    implementation("net.dv8tion:JDA:6.5.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
}

kotlin {
    jvmToolchain(21)
}
```

`extensions` exposes `core` and supplies the installer used below. JDA is a compile-only dependency of the toolkit, so your application must add it explicitly. For lower-level APIs without the installer, depend on `core` instead.

### Optional Gradle plugin

The plugin ID matches the publishing group: `dev.mineking.discord.toolkit`. Resolve its matching version through your plugin repositories before adding it to `plugins`:

```kotlin
id("dev.mineking.discord.toolkit") version "<available-toolkit-version>"
```

Configure only the capabilities you need:

```kotlin
discordToolKit {
    core {
        stateReferences = true
    }
    extensions()
    localization {
        basePackage = "com.example.bot"
        resources { directory = layout.projectDirectory.dir("localization") }
    }
}
```

- `core { ... }` adds the core library; `stateReferences = true` enables compiler support for state references such as `count.ref`.
- `extensions()` adds the extensions library.
- `localization { ... }` enables KSP, localization dependencies, and catalog validation. The default YAML loader reads the project's `localization/` directory, and required locales default to English (US). Resource packaging is enabled independently by the explicit `resources` block.

> [!NOTE]
> Compiler support and localization setup are opt-in; applying the plugin alone does not enable them.

## Your first command

Set `DISCORD_TOKEN` in your process environment, then run this Kotlin entry point with the dependencies above:

```kotlin
import de.mineking.discord.command.runtime.SyncMode
import de.mineking.discord.extensions.installDiscordToolKit
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import net.dv8tion.jda.api.JDABuilder

suspend fun main() = coroutineScope {
    val token = requireNotNull(System.getenv("DISCORD_TOKEN")) {
        "Set DISCORD_TOKEN before starting the bot"
    }
    val jda = JDABuilder.createDefault(token).build().awaitReady()

    try {
        installDiscordToolKit(jda, this) {
            commands {
                global {
                    slashCommand("ping", "Check whether the bot is online") {
                        execute {
                            reply("Pong!")
                        }
                    }
                }
                autoSync(SyncMode.Upsert)
            }
        }
        awaitCancellation()
    } finally {
        jda.shutdown()
    }
}
```

The installer attaches the configured listeners to JDA. `autoSync(SyncMode.Upsert)` synchronizes commands at startup while retaining undeclared commands. Global command availability may take time to propagate. Keep the supplied coroutine scope alive while the bot is running, and cancel it during shutdown.

> [!NOTE]
> The default `autoSync()` mode can replace a target's command set and remove undeclared commands. Use `SyncMode.Upsert` when undeclared commands must be retained.

## Command options

Replace the `slashCommand` declaration inside `global { ... }` in the first example with this command. Put the imports at the top of your Kotlin file:

```kotlin
import de.mineking.discord.command.option.optional
import de.mineking.discord.command.option.required

// Inside global { ... }
slashCommand("greet", "Send a greeting") {
    val name = stringOption("name", "Who to greet", required()) {
        minLength = 1
        maxLength = 80
    }
    val times = integerOption("times", "How many greetings", optional(1)) {
        minValue = 1
        maxValue = 5
    }
    val style = stringOption("style", "Greeting style", optional("casual")) {
        choice("casual", "Casual")
        choice("formal", "Formal")
    }

    execute {
        val greeting = if (style.value() == "formal") "Good day" else "Hello"
        reply(List(times.value()) { "$greeting, ${name.value()}!" }.joinToString("\n"))
    }
}
```

Declare options while building the command; read them with `.value()` inside its handler. `required()` yields a non-null value, `optional(default)` supplies a default, and `optional()` yields a nullable value when omitted. Required options should precede optional ones. Other builders include `booleanOption`, `userOption`, `roleOption`, and channel options.

## Menus, state, and interactive components

This counter menu keeps its value between interactions. Add these imports and helper function to your bot's Kotlin file:

```kotlin
import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.state.state

fun MenuRuntime.registerCounter() = registerMessageMenu<Int>("counter") {
    var count by state("count", fromInput { input })
    val increment = action("increment") { count++ }
    val reset = action("reset") { count = 0 }

    text("Count: $count")
    actionRow {
        button(increment, "+1")
        button(reset, "Reset")
    }
}
```

Inside `installDiscordToolKit(jda, this) { ... }`, register the menu and a command that opens it:

```kotlin
val counter = menus { registerCounter() }
commands {
    global {
        slashCommand("counter", "Open an interactive counter") {
            val start = integerOption("start", "Starting value", optional(0))
            execute { replyMenu(counter, start.value()) }
        }
    }
    autoSync(SyncMode.Upsert)
}
```

Use the `optional` and `SyncMode` imports from the earlier examples. `menus { ... }` installs the menu listener using the same runtime that registered the menu.

`state("count", ...)` declares persistent menu state; `fromInput { input }` supplies its initial value when the menu opens. Actions update that state and the menu is rendered again. Explicit keys identify state and actions across interactions, so keep them stable and unique within their scope. These examples do not require the state-reference compiler plugin.

### Persistent state and size limits

Menu `state` is **restart-persistent**: all persistent menu state is serialized into the components' **custom IDs**, not held in a server-side session or database. A later interaction carries the snapshot back to the bot, even after a process restart. Register compatible menu definitions again, keeping menu IDs, scoped state/action keys, and serializers compatible so existing messages can still be handled.

> [!IMPORTANT]
> State is a small snapshot, not general-purpose storage. Discord limits each custom ID to **100 characters**. The runtime distributes the payload across available carriers, but protocol overhead and available components constrain capacity; oversized state throws `MenuStateTooLarge`.

The current snapshot wire format is **v5**. Snapshots from older formats are rejected; reopen existing menus after upgrading across a wire-format change. Carrier counts are not stored: missing or extra empty carriers are accepted only when the complete payload remains available. Missing payload data, malformed fragments, and duplicate IDs still fail validation.

Use state economically:

- Store entity IDs, small selections, flags, counters, and page numbers—not entire entities, API responses, or large lists.
- Resolve an entity by ID during rendering; load large data from your database or service. Keep durable business data there, rather than treating a message snapshot as its authoritative record.
- Store a page/filter and query the current results instead of serializing every result. Keep bound action arguments small too; those also travel in interaction IDs.
- Use `cache` for transaction-local work and `memory` for optional runtime storage, not as replacements for durable storage.

> [!WARNING]
> State is not signed or encrypted. Do not put secrets in it or treat a stored entity ID as proof of authorization; recheck access when resolving it.

For example, this menu stores only a `Long` ID and fetches the entity for presentation. Supply your application's repository lookup as `fetchEntity`:

```kotlin
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.renderOnly
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.state.CacheKey
import de.mineking.discord.menu.state.state

data class Entity(val id: Long, val name: String)

fun registerEntityMenu(
    runtime: MenuRuntime,
    fetchEntity: suspend (Long) -> Entity,
) = run {
    val entityKey = CacheKey<Entity>()

    runtime.registerMessageMenu<Long>("entity") {
        val entityId by state("entityId", fromInput { input })
        renderOnly {
            val entity = cache(entityKey) { fetchEntity(entityId) }
            text(entity.name)
        }
    }
}
```

The entity needs no state serializer because it is never put in persistent state. Handle missing/deleted entities and access checks in your lookup. Render-time fetching keeps the lookup out of action reconstruction.

### Memory and transaction cache

| API | Lifetime | Typical use |
| --- | --- | --- |
| `state` | Serialized snapshot carried by Discord interactions; survives bot restarts. | Small menu values needed by future interactions. |
| `cache` | One execution transaction, including reconstruction, callback, and final render. | Reusing a lookup or calculation within that transaction. |
| `memory` | The lifetime of one `MenuRuntime`; lost on restart or runtime replacement. | Shared runtime values or services. |

Every `MenuScope`, including action callbacks, exposes `memory` and `cache` stores. Use `store[key]` to read, `store[key] = value` to replace, `key in store` to check presence, and `store.remove(key)` to remove. Reading an absent key throws; a stored nullable value may be null. `store.getOrNull(key)` returns null for either case. A store view retains the menu and key path where it was obtained. Writes require an active declaration or action body.

Both stores implement `Store<K>` and their keys implement `StoreKey<T, K>`, with `K` identifying the key family (`MemoryKey<*>` or `CacheKey<*>`). Shared utilities can use these interfaces without losing the key's value type or allowing cache keys in memory stores.

Only declaration scopes have initializer helpers: `memory(key) { ... }` initializes runtime memory atomically and supports suspension; `cache(key) { ... }` initializes transaction-local values and supports suspension. Both reuse existing values, including null, and retry after initializer failure. Cache initialization is intended for sequential declarations, not concurrent single-flight loading. Actions read or write through the properties instead of invoking initializer helpers.

**`cache`** uses identity-based `CacheKey<T>` keys. Declare the key outside the repeatable menu body, as in the entity example. Its scope controls sharing within the transaction:

- `CacheScope.Key` (default): one entry per declaring menu and explicit `key(...)` path.
- `CacheScope.Menu`: one entry per declaring menu, across its key paths; nested menus are separate.
- `CacheScope.Transaction`: one entry shared across all menus and key paths in the same transaction.

For example, `CacheKey<Entity>(CacheScope.Transaction)` shares a lookup across parent/child reconstruction. All scopes remain transaction-local: a new transaction starts a new cache. Creating a fresh key creates a separate entry.

`lazy(default) { provider() }` creates a `DeferredValue<T>` whose suspending `await()` evaluates the provider only when needed. During handler reconstruction in `MenuPhase.Handle`, `await()` returns `default` without starting the provider; inside an action callback it evaluates or joins the provider. Concurrent eligible awaits share an attempt, and both successful values and failures are reused on later awaits. To share the wrapper—and therefore its successful result—between the action and final render in the same transaction, cache it with a stable key:

```kotlin
import de.mineking.discord.menu.DeferredValue
import de.mineking.discord.menu.lazy
import de.mineking.discord.menu.state.CacheKey

private val lookupKey = CacheKey<DeferredValue<Entity?>>()

// Inside a menu body, outside renderOnly:
val lookup = cache(lookupKey) { lazy(null) { findEntity() } }
val showEntity = action("show-entity") {
    val entity = lookup.await()
    // Use entity in the action.
}
```

A later render in that same transaction can await `lookup` and reuse its result. The cache key must have the same menu/key-path scope in both passes. A new interaction starts a new transaction and therefore a new cached wrapper. `DeferredValue` is bound to that transaction: await it only from an active declaration or action body, and do not retain it for use in later interactions.

The entity example initializes its cached value inside `renderOnly`, so it is **not available to action callbacks during handling**. If an action needs it, call `cache(entityKey) { ... }` outside `renderOnly`, before declaring the action, then read `cache[entityKey]` in the callback at the same key path. Use `cache[entityKey] = value` to replace it or `cache.remove(entityKey)` to make the next declaration-time initializer recompute it. Invalidate or replace it when its dependencies change; the key does not automatically include an entity ID or other input.

**`memory`** uses a stable `MemoryKey<T>` with a sharing scope:

- `MemoryScope.Runtime`: shared across every menu and key path in the runtime.
- `MemoryScope.Menu`: shared within one declaring menu, across its key paths; nested menus are separate.
- `MemoryScope.Key` (default): shared within one declaring menu and explicit `key(...)` path. Layout nesting does not introduce a key scope.

> [!WARNING]
> No memory scope is per-message or per-user. Two messages for the same menu/path can share the same memory entry. Use an explicit ID-indexed map when that distinction matters, and provide eviction/invalidation for caches.

For example, a runtime-wide interaction counter can use a thread-safe in-memory value:

```kotlin
import de.mineking.discord.menu.state.MemoryKey
import de.mineking.discord.menu.state.MemoryScope
import java.util.concurrent.atomic.AtomicInteger

// Declare once, outside the repeatable menu body.
private val clickCountKey = MemoryKey<AtomicInteger>(MemoryScope.Runtime)

// Inside a menu body, outside renderOnly:
memory(clickCountKey) { AtomicInteger() }
val recordClick = action("record-click") {
    memory[clickCountKey].incrementAndGet()
    rerender()
}
renderOnly {
    text("Runtime clicks: ${memory[clickCountKey].get()}")
    actionRow { button(recordClick, "Record click") }
}
```

The initializer may suspend and is atomic per memory key, but mutable values still need their own concurrency safety. Neither memory nor cache changes automatically request a rerender; the example calls `rerender()` explicitly. Runtime memory has no built-in TTL, eviction, or size limit, and is not restart-persistent.

### Menu lifecycle and `renderOnly`

A menu body is a **repeatable declaration**, not a one-time setup callback:

1. **Creation (`MenuPhase.Render`):** the body initializes missing state and builds the initial message or modal.
2. **Interaction (`MenuPhase.Handle`):** the runtime restores the interaction's state snapshot and reruns declarations to reconstruct the selected action. Reconstruction can stop as soon as the action is found; code after its declaration is not guaranteed to run.
3. **Callback:** the selected action executes once against the restored state.
4. **Update (`MenuPhase.Render`):** the body runs again if serialized state changed or the action requested `rerender()`. An unchanged action does not automatically redraw the message. Replies and navigation can change which menu is rendered.

Use `renderOnly` for presentation and render-time data loading. Its block runs only while rendering the **visible menu**, not during handling or reconstruction of a nested menu's parents. Here is an alternative counter showing that separation:

```kotlin
import de.mineking.discord.menu.renderOnly

// Uses the other imports from the counter example.
fun MenuRuntime.registerLifecycleCounter() = registerMessageMenu<Int>("lifecycle-counter") {
    var count by state("count", fromInput { input })
    val increment = action("increment") { count++ }
    val setCount = action<Int>("set-count") { count = it }

    renderOnly {
        text("Count: $count")
        actionRow {
            button(increment, "+1")
            button(setCount.bind(0), "Reset")
        }
    }
}
```

> [!IMPORTANT]
> A menu body runs repeatedly and may stop early during action reconstruction. Keep state, actions, and callback machinery outside `renderOnly` and other conditionals.

**Declaration rules:**

- Declare state and actions outside `renderOnly`, with stable keys and control flow that is also available during handling. Declare state before actions that use it. Do not perform one-off external side effects in the repeatable menu body; put interaction-triggered effects in the action callback.
- `action`, action adapters such as `map` and `partial`, action-level `bindPartial(value) { ... }`, and composition with `+` declare callback machinery. They must be outside `renderOnly` and cannot be declared inside action callbacks. A helper that declares any of these has the same restriction, even if called from a component builder.
- `Action.bind(value)` only captures input, so it **is allowed inside `renderOnly`**, as shown above. Likewise, a `PartialAction` declared outside can have its capture bound inside; that is different from declaring a partial adapter there.
- Keep nested-menu declarations (`menuButton`, `modalButton`), modal values, and modal submission handlers outside `renderOnly`. Wrapping the earlier submenu or modal examples wholesale in `renderOnly` is not valid: they declare navigation or callback machinery as well as presentation.
- State declarations also belong outside `renderOnly` so their handles can be restored during handling, even though state currently lacks the runtime guard that rejects action declarations there.

`renderOrElse(default) { ... }` calculates a render-time value and returns `default` during handling. Unlike `renderOnly`, it also runs while reconstructing parents in the Render phase; its block has the same declaration restrictions. Use `initialize { ... }` for creation-only assignments to state already declared before that block, not for declaring new state.

### Deferred component placement

Use `captureComponents` when a component definition returns a value needed before placing its components:

```kotlin
import de.mineking.discord.menu.components.captureComponents

val (value, insert) = captureComponents {
    actionRow {
        button(Action.None, "Deferred")
        42
    }
}
text("Result: $value")
insert() // Adds the captured row here, after the text.
```

The definition runs immediately, including suspension, state/action declarations and other side effects. Only additions to its component scope's tree are captured. If `insert` is never called, those components are omitted. Call `captureComponents` outside `renderOnly` when the definition declares state or actions, so handling can reconstruct them.

The insertion function can be called once, in the same active declaration body, on the original scope or another scope accepting the captured component type. It cannot be retained across declaration bodies, invoked from an action, or used by a launched child coroutine. Captured components retain their declaration-time key path, context and transformers; placement does not rebase them. Nested captures are supported. If a definition throws, its tree additions are discarded, but other side effects are not rolled back.

### Component presentation and IDs

Use `withComponentTransformer` to apply presentation changes to components declared in a scope. For example, inside the counter menu, this renders its button as a primary button:

```kotlin
import de.mineking.discord.menu.components.ComponentTransformationMode
import de.mineking.discord.menu.components.withComponentTransformer
import net.dv8tion.jda.api.components.buttons.Button
import net.dv8tion.jda.api.components.buttons.ButtonStyle

// Inside the counter menu body, using its increment action:
withComponentTransformer(
    transform = { component ->
        if (component is Button) component.withStyle(ButtonStyle.PRIMARY) else component
    },
    mode = ComponentTransformationMode.ParentFirst,
) {
    actionRow { button(increment, "+1") }
}
```

Components are transformed **child-first**: a layout receives its already-transformed children. A transformer may change presentation, but must preserve the component type, numeric ID, custom ID, and the identities and order of its children. Each transformer in a composed chain is checked separately.

When transformation scopes are nested, “parent” means the **outer scope's transformer**, not a parent layout. The mode determines which transformers run on each component:

- `ParentFirst`: outer transformer, then local transformer.
- `LocalFirst`: local transformer, then outer transformer.
- `Replace`: local transformer only.

These modes do not change the child-first traversal order.

Use `disabledIf(condition) { ... }` to disable buttons and selects in a scope, including native components:

```kotlin
import de.mineking.discord.menu.components.disabledIf

disabledIf(isSaving) {
    actionRow { button(saveAction, "Save", disabled = !isValid) }
}
```

Component `disabled` flags default to `false`. A true `disabledIf` adds a `ParentFirst` transformer; false leaves the existing chain unchanged, so nested false conditions or component flags do not re-enable controls. Explicit nested transformers can still replace the chain or override its result. Modal fields are unaffected. Disabling is presentation only; action handlers must still validate permissions and inputs.

> [!NOTE]
> Native JDA subtrees use JDA's replacement traversal. In JDA 6.5, it does not visit the input inside a native `Label`. Use the toolkit's `label { ... }` builder if that input needs transformation.

Create interactive controls with action-bound builders such as `button(action, ...)`. Use `Action.None` when the control has no callback. The runtime supplies both the custom ID carrying state and the numeric ID identifying its action binding; transformers must leave both unchanged.

Use the toolkit’s builders for both visual components (`text`, `separator`, layouts) and interactive controls. Use `component(nativeComponent)` when you need to insert a component created directly with JDA. It rejects components or descendants with non-null custom IDs; interactive controls must use action-bound builders.

Normally, leave native numeric IDs unset. If supplied, they are preserved, but positive IDs must not collide with each other or with generated IDs.

### Implicit state keys

You can omit the key when delegating a local property:

```kotlin
// Inside a menu body:
var count by state(0)                       // Implicit key: "count"
val label by state("Counter")               // Implicit key: "label"
var initialCount by state(fromInput { input }) // Implicit key: "initialCount"
```

The delegated **property name** becomes the key within the current declaration scope. This uses ordinary Kotlin delegation and does **not** require the compiler plugin. The slot is declared when the property is delegated; an explicit-key call such as `state("count", 0)` declares it immediately and also returns a handle you can retain.

> [!TIP]
> Renaming an implicitly keyed property changes its persisted identity. Use an explicit key when a Kotlin rename should leave existing menu state intact.

Keys must be unique within their scope; repeated reusable component instances need separate `key(...)` scopes rather than duplicate state declarations. Initializer lambdas run only when the scoped slot is absent, not on every interaction.

For example, these independent scopes allow the same local property name without a collision:

```kotlin
import de.mineking.discord.menu.key

// Inside a menu body:
key("left") {
    var count by state(0) // "left/count"
    text("Left: $count")
}
key("right") {
    var count by state(0) // "right/count"
    text("Right: $count")
}
```

Nested scope prefixes compose. Use stable instance identifiers for repeated components, rather than list positions that may change when items are reordered. Scope keys must be nonempty and cannot contain `/`.

### State references

A delegated property normally gives you its **value**. With compiler support enabled, `count.ref` gives you its backing `MutableState<Int>` instead, allowing reusable components to update the same slot.

Enable the toolkit Gradle plugin's compiler feature:

```kotlin
discordToolKit {
    core {
        stateReferences = true
    }
}
```

This alternative counter uses an implicit key and passes its state to a reusable button component. Use `menus { registerRefCounter() }` instead of `menus { registerCounter() }` in the installer example:

```kotlin
import de.mineking.discord.menu.action
import de.mineking.discord.menu.components.text
import de.mineking.discord.menu.message.components.MessageComponentScope
import de.mineking.discord.menu.message.components.actionRow
import de.mineking.discord.menu.message.components.button
import de.mineking.discord.menu.runtime.MenuRuntime
import de.mineking.discord.menu.state.MutableState
import de.mineking.discord.menu.state.ref
import de.mineking.discord.menu.state.state
import net.dv8tion.jda.api.components.actionrow.ActionRowChildComponent

fun MenuRuntime.registerRefCounter() = registerMessageMenu<Int>("ref-counter") {
    var count by state(fromInput { input })
    text("Count: $count")
    actionRow { counterButtons(count.ref) }
}

private fun MessageComponentScope<ActionRowChildComponent>.counterButtons(
    counter: MutableState<Int>,
) {
    var value by counter

    val increment = action("increment") { value++ }
    val decrement = action("decrement") { value-- }

    button(increment, "+1")
    button(decrement, "-1")
}
```

The helper delegates to the existing handle; it does not declare a second state slot. The compiler rewrites `.ref` to access that handle without reading the property's value. It supports local properties delegated to `MutableState`, not arbitrary values, read-only `State` delegates, or widened property types.

Without compiler support, retain the handle explicitly and pass it directly:

```kotlin
// Inside a menu body; no .ref or compiler feature needed:
val counter = state("count", fromInput { input })
var count by counter
text("Count: $count")
actionRow { counterButtons(counter) }
```

### Parameterized actions

An `action<P>` declares a handler that still needs input of type `P`. For example, one action can serve several increment buttons. Inside the counter menu body, replace the separate increment/reset actions and their row with:

```kotlin
val change = action<Int>("change") { delta -> count += delta }

actionRow {
    button(change.bind(-1), "-1")
    button(change.bind(1), "+1")
    button(change.bind(10), "+10")
}
```

`bind(value)` returns an invocation with no remaining input, suitable for a button. It does **not** execute the handler: the bound value is serialized when binding and delivered when that button is clicked. Later mutations of the original value do not change the binding. Declare the action once with a stable key, then reuse it with different arguments instead of redeclaring that key for every button. Captured values need serializers and should be small because they travel in interaction IDs; custom serializable types also need Kotlin serialization setup.

> [!NOTE]
> Neither parameterized actions nor implicit state keys require the toolkit compiler plugin. The `.ref` convenience does require `core { stateReferences = true }`.

Components can supply input themselves. The `action<List<String>>("choose")` in the next example receives values from the select interaction, so it is passed to `stringSelect` without binding. Buttons supply no such input, which is why `change.bind(...)` is needed above.

### Selects and modal input

To add a selection and a rename dialog, add these imports:

```kotlin
import de.mineking.discord.menu.components.stringSelect
import de.mineking.discord.menu.message.components.modalButton
import de.mineking.discord.menu.modal.components.label
import de.mineking.discord.menu.modal.components.textInput
import de.mineking.discord.menu.modal.modalValue
```

Inside `registerMessageMenu<Int>("counter") { ... }`, declare the extra state and action alongside `count` and `increment`:

```kotlin
var name by state("name", "Counter")
var selected by state("selected", emptyList<String>())
val choose = action<List<String>>("choose") { values -> selected = values }
```

Then add these components to the same menu body after the existing counter row:

```kotlin
text("$name — selected: ${selected.joinToString()}")
actionRow {
    stringSelect(choose, range = 0..2) {
        option("one", "One", default = "one" in selected)
        option("two", "Two", default = "two" in selected)
    }
}
actionRow {
    modalButton("rename", "Rename") {
        title("Rename counter")
        val newName = modalValue<String>("new-name")
        label("Name") {
            textInput(action = newName.bind(), value = name, maxLength = 30)
        }
        onSubmit { name = newName.value() }
    }
}
```

The select action receives the selected option **values**, not their labels. `range = 0..2` allows no selection or up to two selections. Read modal values inside `onSubmit`; after submission the parent menu is shown again. Opening a modal must be the initial interaction response, so do not defer that response first.

## Submenus

A nested menu can share its parent's state and actions. Add these imports:

```kotlin
import de.mineking.discord.menu.Defer
import de.mineking.discord.menu.message.components.menuButton
```

Add the following row inside the counter menu body, where `count` and `increment` are available:

```kotlin
actionRow {
    menuButton("details", "Details", defer = Defer.Edit) { back ->
        text("Current count: $count")
        actionRow {
            button(increment, "+1")
            menuButton("more", "More", defer = Defer.Edit) { parent ->
                text("This is a second-level submenu. Count: $count")
                actionRow { button(parent, "Back to details") }
            }
            button(back, "Back to counter")
        }
    }
}
```

Each `menuButton` supplies a back action for its immediate parent. Updating `count` in the details view updates the same state used by the main counter; it does not create a separate counter. `Defer.Edit` acknowledges navigation as an edit to the existing message.

## Localization

Localization uses typed Kotlin bundle interfaces and ICU MessageFormat messages. YAML is the built-in catalog format; custom loaders can supply catalogs at runtime and during KSP processing. The Gradle plugin configures build-time validation and generates binding helpers with KSP.

### 1. Enable localization

With the toolkit Gradle plugin applied as described above, configure `build.gradle.kts` (put the import at the top):

```kotlin
import net.dv8tion.jda.api.interactions.DiscordLocale

discordToolKit {
    localization {
        basePackage = "com.example.bot"
        locales = listOf(DiscordLocale.ENGLISH_US, DiscordLocale.GERMAN)
        resources { directory = layout.projectDirectory.dir("localization") }
    }
}
```

> [!NOTE]
> No separate KSP setup is needed. Both configured locales must supply the declared bundles.

### 2. Declare a bundle

Create `src/main/kotlin/com/example/bot/text/CounterText.kt`:

```kotlin
package com.example.bot.text

import de.mineking.discord.localization.LocalizationBundle

@LocalizationBundle
interface CounterText {
    val userName: String
    val count: Int

    fun title(): String
    fun valueLabel(): String
    fun confirmRemoval(itemName: String): String
}
```

Properties are shared message arguments; method parameters are arguments for that particular message.

### 3. Add translation catalogs

Paths are relative to the **project root**, not `src/main/resources`. The package suffix after `basePackage` is `text`, and the inferred bundle name is `counterText`.

`localization/en-US/text/counterText.yml`:

```yaml
title: "{userName}'s counter"
valueLabel: "{count, plural, one {# item} other {# items}}"
confirmRemoval: "Remove {itemName} from {userName}'s counter?"
```

`localization/de/text/counterText.yml`:

```yaml
title: "Zähler von {userName}"
valueLabel: "{count, plural, one {# Eintrag} other {# Einträge}}"
confirmRemoval: "{itemName} aus dem Zähler von {userName} entfernen?"
```

`valueLabel` uses ICU MessageFormat plural rules; `#` expands to the count.

### 4. Bind and use translations

After KSP runs, the generated `count` and `userName` helpers are available in the bundle's package. This standalone example does not need a Discord connection:

```kotlin
package com.example.bot

import com.example.bot.text.CounterText
import com.example.bot.text.count
import com.example.bot.text.userName
import de.mineking.discord.localization.runtime.TranslationManager
import de.mineking.discord.localization.source.yaml.YamlCatalogLoader
import net.dv8tion.jda.api.interactions.DiscordLocale

fun main() {
    val translations = TranslationManager(DiscordLocale.ENGLISH_US, YamlCatalogLoader.resources())
    var currentCount = 1
    val text = translations.bind<CounterText>(DiscordLocale.GERMAN) {
        userName { "Ada" }
        count { currentCount }
    }

    println(text.title())                 // Zähler von Ada
    println(text.valueLabel())            // 1 Eintrag
    currentCount = 3
    println(text.valueLabel())            // 3 Einträge
    println(text.confirmRemoval("Widget"))
}
```

Supply a provider for every bundle property. Providers are evaluated when messages are resolved, so changing `currentCount` changes the next result. In a bot handler you can send the resolved string with `reply(text.valueLabel())`; bind the bundle to the locale you want for that interaction.

For user-locale helpers, localized command metadata, and menus working together, see the [counter example](test/src/main/kotlin/de/mineking/discord/example/Counter.kt) and its [build configuration](test/build.gradle.kts). That example also enables state-reference compiler support and reads its token from `TOKEN`.

### Custom catalog sources

Pass a `CatalogLoader` to `TranslationManager` to load translations from another format or an application-owned store. A loader returns a `TranslationCatalog` of locale-indexed trees. The builder accepts fully qualified dotted message paths:

```kotlin
import de.mineking.discord.localization.source.CatalogLoader
import de.mineking.discord.localization.catalog.TranslationCatalog

val loader = CatalogLoader {
    TranslationCatalog.Builder()
        .put(DiscordLocale.ENGLISH_US, "text.counterText.title", "{userName}'s counter")
        .put(DiscordLocale.ENGLISH_US, "text.counterText.valueLabel", "{count} items")
        .put(DiscordLocale.ENGLISH_US, "text.counterText.confirmRemoval", "Remove {itemName} from {userName}'s counter?")
        .build()
}
val translations = TranslationManager(DiscordLocale.ENGLISH_US, loader)
```

The loader runs at construction and on `reload()`. Format-independent validation, locale fallback, and atomic reload apply to custom sources too. For explicitly declared empty bundles, call `section(locale, "bundle.namespace")` on the builder so they are validated as incomplete rather than treated as absent. Alternatively, construct `TranslationCatalog(locales)` from nested `CatalogNode.Section` and `CatalogNode.Message` nodes; section child names are individual, undotted path segments. `locales` and section `children` are immutable snapshots, and `section.node("nested.message")` resolves a dotted path.

`YamlCatalogLoader.directory(path)` and `YamlCatalogLoader.resources()` provide the built-in loaders; their `load()` method returns a `TranslationCatalog`. Pass a loader explicitly: `TranslationManager(defaultLocale, YamlCatalogLoader.directory(path))` or `TranslationManager(defaultLocale, YamlCatalogLoader.resources())`. For a custom resource directory and class loader, use `TranslationManager(defaultLocale, YamlCatalogLoader.resources(resourceDirectory, classLoader), classLoader)`.

### Custom sources at build time

KSP needs the catalog too: it validates messages and generates typed accessors for their placeholders. Put the custom loader in a **separate compiled module**, for example `:translation-loader`, with a dependency on the toolkit's `localization` artifact. Alongside the `loader` definition above, expose a public factory with a public no-argument constructor:

```kotlin
package com.example.translations

import de.mineking.discord.localization.source.CatalogLoader
import de.mineking.discord.localization.source.CatalogLoaderContext
import de.mineking.discord.localization.source.CatalogLoaderFactory

class ApplicationCatalogFactory : CatalogLoaderFactory {
    override fun create(context: CatalogLoaderContext): CatalogLoader = loader
}
```

The consuming project's `build.gradle.kts` selects it explicitly:

```kotlin
dependencies {
    add("ksp", project(":translation-loader"))
    // Add to kspTest too if test sources declare localization bundles.
}

discordToolKit {
    localization {
        basePackage = "com.example.bot"
        locales = listOf(DiscordLocale.ENGLISH_US)
        loader {
            factoryClass = "com.example.translations.ApplicationCatalogFactory"
            // Defaults to project/localization for every factory:
            // directory = layout.projectDirectory.dir("translations")
            val settingsFile = layout.projectDirectory.file("translation-settings.json")
            inputs.from(settingsFile)
            options.put("variant", "public")
        }
    }
}
```

The factory receives the directory, string options, and declared input paths through `CatalogLoaderContext` (the directory remains nullable for callers outside the Gradle plugin). KSP creates one catalog snapshot per processor run. Loader implementations must be on the KSP processor classpath, not only the application's runtime classpath; they cannot be declared in the consuming source set itself.

All loaders use the same declarative `loader` block; no live loader instance is serialized into KSP. `factoryClass` defaults to `de.mineking.discord.localization.source.yaml.YamlCatalogLoaderFactory`. Every factory gets the default directory (`localization`), unless `loader.directory` is explicitly overridden. YAML is an ordinary built-in factory, and its directory can be overridden with `loader { directory = layout.projectDirectory.dir("translations") }`.

`resources.directory` defaults to `loader.directory`, regardless of the selected factory. When that directory is set, the plugin automatically copies its YAML files into main resources and writes their resource index; tests inherit that copy. Override the packaging directory with `resources { directory = layout.projectDirectory.dir("translations") }`. For other formats, configure ordinary Gradle resources as required by your loader. Pass the corresponding runtime loader to `TranslationManager`. Track all files read by the build-time loader through `directory` or `inputs`; factory names, options, and these files are task inputs. Untracked remote changes cannot invalidate Gradle's up-to-date checks.

> [!TIP]
> Files declared in `loader.inputs` are both tracked by Gradle and exposed to the factory as `context.inputs: List<Path>`—no duplicate path options are needed. For the single-file example above, read `context.inputs.single()` inside `create(context)` and pass that path to your loader. Provider-backed task outputs retain their producer dependencies.

`context.inputs` is an immutable snapshot of sorted absolute paths, separate from `context.directory`; input directories are passed as directory paths, not expanded into their files. It is empty when no additional inputs are declared. Use `context.options` for non-file settings such as `variant`, and `context.directory` for the conventional catalog root.

### Operational considerations

- Keep serialized menu state and captured action arguments small; use IDs and external storage for larger data, as described in [Persistent state and size limits](#persistent-state-and-size-limits).
- Application emoji initialization reconciles registered emoji bases and can delete application emojis outside those bases. Review the registered set before enabling it on an existing bot.

## Project layout

| Path | Purpose |
| --- | --- |
| [`core/`](core/) | Commands, menus, interaction handling, emojis, and Markdown utilities. |
| [`extensions/`](extensions/) | Toolkit installer, UI helpers, and localization integration. |
| [`localization/`](localization/) | Translation runtime and YAML catalog support. |
| [`localization/processor/`](localization/processor/) | KSP processor for localization bundles. |
| [`compiler-plugin/`](compiler-plugin/) | Kotlin compiler support for state references. |
| [`gradle-plugin/`](gradle-plugin/) | Optional Gradle integration, built as a main-build subproject. |
| [`test/`](test/) | Independent consumer build with integration tests and example bot code. |
| [`buildSrc/`](buildSrc/) | Shared build, testing, and publishing conventions. |

## Building and checking

Run both builds from the repository root:

```sh
./gradlew check
./gradlew -p test check
```

The first command checks the libraries and plugins, including their module-local tests in `src/test`. The second checks the external consumer build, which resolves the toolkit plugin and libraries from the main build through composite-build substitution; publishing to Maven Local is not required.

Run an individual module's tests with, for example:

```sh
./gradlew :core:test
./gradlew :localization:processor:test
```

Shared interaction doubles and consumer-compilation helpers live in `core/src/testFixtures`. Localization bundles, generated bindings, and catalogs live in `localization/processor/src/testFixtures` and are shared with the localization runtime tests. Consume these through Gradle's `testFixtures(...)` dependencies rather than copying helpers or adding another module's test sources to a source set.

To run an individual consumer test:

```sh
./gradlew -p test test --tests 'de.mineking.discord.test.gradle.ToolkitCompilerPluginTest'
```
