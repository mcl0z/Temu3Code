package com.tajchert.trefoil.core.model

/** Point-in-time host CPU and memory snapshot returned by `server.getHostResources`. */
data class HostResourcesSnapshot(
    val sampledAt: String?,
    val cpuUtilization: Double?,
    val cpuCount: Int?,
    val availableMemoryBytes: Long?,
    val totalMemoryBytes: Long?,
)
