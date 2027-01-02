package com.mdfpva.asl.domain.model

/**
 * One user-owned installation of a catalog distro.
 *
 * [definitionId] identifies the distro family and [id] identifies this
 * particular rootfs. The display name is metadata only and must never be used
 * to build filesystem paths.
 */
data class DistroInstance(
    val id: String,
    val definitionId: String,
    val name: String,
    val installed: Boolean,
)

/** Builds the runtime-facing distro value for this instance. */
fun DistroInstance.asDistro(definition: Distro): Distro {
    require(definition.id == definitionId) { "Distro definition does not match this instance." }
    return definition.copy(
        id = id,
        definitionId = definitionId,
        displayName = name,
    )
}
