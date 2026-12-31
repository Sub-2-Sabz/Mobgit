package io.github.sub2sabz.mobgit.core.accounts

enum class Provider(
    val title: String,
    val defaultHost: String,
    val tokenUser: String,
    val tokenPage: String,
    val supportsBrowserLogin: Boolean,
) {
    GITHUB("GitHub", "github.com", "x-access-token", "https://github.com/settings/tokens", true),
    GITLAB("GitLab", "gitlab.com", "oauth2", "https://gitlab.com/-/user_settings/personal_access_tokens", true),
    BITBUCKET("Bitbucket", "bitbucket.org", "x-bitbucket-api-token-auth", "https://id.atlassian.com/manage-profile/security/api-tokens", false),
    CODEBERG("Codeberg", "codeberg.org", "", "https://codeberg.org/user/settings/applications", false),
    GITEA("Gitea / Forgejo", "gitea.com", "", "https://gitea.com/user/settings/applications", false),
    AZURE("Azure DevOps", "dev.azure.com", "token", "https://dev.azure.com", false),
    OTHER("Other", "", "", "", false),
}

/** Secrets are stored encrypted (see SecretBox); the fields here hold ciphertext. */
data class Account(
    val id: String,
    val label: String,
    val provider: Provider,
    val host: String,
    val username: String,
    val name: String = "",
    val email: String = "",
    val token: String = "",
    val privateKey: String = "",
    val publicKey: String = "",
)
