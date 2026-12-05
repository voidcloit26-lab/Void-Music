package com.mochyy.mochymusic.guardian

import java.text.Normalizer

/** Pure conflict policy for the editable account profile name. */
internal object ProfileNameSyncPolicy {
    fun localNameBelongsToAccount(storedAccount: String?, currentAccount: String): Boolean {
        require(currentAccount.matches(Regex("[a-f0-9]{32}")))
        require(storedAccount == null || storedAccount.matches(Regex("[a-f0-9]{32}")))
        return storedAccount == null || storedAccount == currentAccount
    }

    fun limitNameInput(value: String): String {
        val normalized = Normalizer.normalize(value, Normalizer.Form.NFC)
        val count = normalized.codePointCount(0, normalized.length)
        return if (count <= 32) normalized
        else normalized.substring(0, normalized.offsetByCodePoints(0, 32))
    }

    fun normalizeName(value: String): String {
        val normalized = Normalizer.normalize(value.trim(), Normalizer.Form.NFC)
        require(normalized.codePointCount(0, normalized.length) in 1..32)
        val bidiControls = setOf(0x061c, 0x200e, 0x200f, 0x202a, 0x202b, 0x202c,
            0x202d, 0x202e, 0x2066, 0x2067, 0x2068, 0x2069)
        require(normalized.codePoints().toArray().none { codePoint ->
            Character.getType(codePoint) == Character.CONTROL.toInt() ||
                Character.getType(codePoint) == Character.SURROGATE.toInt() ||
                codePoint in bidiControls
        })
        return normalized
    }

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
            // An ordinary Save must not silently overwrite a name changed on
            // another device since this local edit was made.
            return Decision.Upload(if (pendingLocalEdit) baseRevision else cloudRevision)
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
