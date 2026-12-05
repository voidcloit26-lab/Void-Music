package com.mochyy.mochymusic.guardian

import android.content.Context

/** Disabled builds never authorize a V2 entitlement. */
internal object GuardianV2Runtime {
    fun allowed(context:Context):Boolean=false
    fun authorizedAccount(context:Context):String?=null
    fun authorizedWorkTicket(context:Context):Any?=null
    suspend fun syncProfileName(context:Context, localName:String, explicitSave:Boolean):Boolean=false
    suspend fun acceptCloudProfileName(context:Context):Boolean=false
    suspend fun keepLocalProfileName(context:Context, localName:String):Boolean=false
    suspend fun refresh(context:Context):Boolean=false
    fun clearIfLocked(context:Context):Boolean { GuardianGate.changed(); return true }
}
