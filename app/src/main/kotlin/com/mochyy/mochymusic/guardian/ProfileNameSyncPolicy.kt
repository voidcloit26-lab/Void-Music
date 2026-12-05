package com.mochyy.mochymusic.guardian

/** Pure conflict policy for the editable account profile name. */
internal object ProfileNameSyncPolicy {
    sealed interface Decision {
        data class Upload(val expectedRevision: Long) : Decision
        data class ApplyCloud(val name: String, val revision: Long) : Decision
        data class Conflict(val remoteName: String?) : Decision
        data class MarkSynced(val revision: Long) : Decision
    }

    fun decide(
        localName: String,
        pendingLocalEdit: Boolean,
        baseRevision: Long,
        cloudRevision: Long,
        cloudName: String?,
        explicitSave: Boolean,
    ): Decision {
        require(baseRevision >= 0L && cloudRevision >= 0L)
        require(cloudRevision == 0L || !cloudName.isNullOrBlank())

        if (explicitSave) {
            require(localName.isNotBlank())
            return Decision.Upload(cloudRevision)
        }

        if (pendingLocalEdit) {
            if (cloudRevision != baseRevision) return Decision.Conflict(cloudName)
            if (localName.isNotBlank()) return Decision.Upload(cloudRevision)
            return if (cloudName != null) Decision.ApplyCloud(cloudName, cloudRevision)
            else Decision.MarkSynced(cloudRevision)
        }

        if (cloudName != null) return Decision.ApplyCloud(cloudName, cloudRevision)
        if (localName.isNotBlank()) return Decision.Upload(cloudRevision)
        return Decision.MarkSynced(cloudRevision)
    }
}
