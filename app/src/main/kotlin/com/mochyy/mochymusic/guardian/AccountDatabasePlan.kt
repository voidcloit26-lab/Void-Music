package com.mochyy.mochymusic.guardian

/** Database construction parameters. The verified-layout factory never allows
 * a destructive fallback. This plan does not authorize account switching. */
internal class AccountDatabasePlan private constructor(
    val name: String,
    val allowDestructiveMigration: Boolean,
    val threads: Int,
    val cacheSizeKiB: Int,
) {
    companion object {
        fun existing(name: String, protected: Boolean, standalone: Boolean): AccountDatabasePlan {
            return AccountDatabasePlan(if (protected) "mochy.db" else name,
                !protected, if (standalone) 4 else 2, if (standalone) 16000 else 4000)
        }

        fun verified(layout: AccountStorageNamespace.Layout, account: String,
                     persistedOwner: String?): AccountDatabasePlan {
            require(AccountStorageNamespace.matchesAuthenticatedSelection(layout, account, persistedOwner))
            return AccountDatabasePlan(layout.databaseName, false, 2, 4000)
        }
    }
}
