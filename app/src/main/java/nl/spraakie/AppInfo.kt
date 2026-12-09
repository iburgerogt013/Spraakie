package nl.spraakie

/** Public contact details of the app (also used in the privacy policy and the Play Store listing). */
object AppInfo {
    /**
     * Developer e-mail for questions and for reports about AI-generated text. Set it once in
     * gradle.properties (spraakie.contactEmail); while it is empty, a report opens the e-mail
     * app without an address filled in.
     */
    val CONTACT_EMAIL: String = BuildConfig.CONTACT_EMAIL

    /** Served by GitHub Pages from the docs/ folder of the repository. */
    const val PRIVACY_POLICY_URL = "https://iburgerogt013.github.io/Spraakie/privacy/"
}
