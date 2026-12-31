package io.github.sub2sabz.mobgit

import android.app.Application
import io.github.sub2sabz.mobgit.core.Settings
import io.github.sub2sabz.mobgit.core.Storage
import io.github.sub2sabz.mobgit.core.accounts.AccountStore
import io.github.sub2sabz.mobgit.core.accounts.Credentials
import io.github.sub2sabz.mobgit.core.accounts.SshKeys
import io.github.sub2sabz.mobgit.core.git.GitRunner
import io.github.sub2sabz.mobgit.core.update.Updater
import java.io.File

/** App-wide services, created once. */
class MobgitApp : Application() {
    val runner by lazy { GitRunner(this) }
    val accounts by lazy { AccountStore(this) }
    val credentials by lazy { Credentials(runner) }
    val sshKeys by lazy { SshKeys(runner) }
    val settings by lazy { Settings(this) }
    val updater by lazy { Updater(this) }
    /** Where new clones go. */
    val reposDir: File
        get() = settings.prefs.value.repoFolder.let { if (it.isBlank()) Storage.defaultFolder else File(it) }
}
