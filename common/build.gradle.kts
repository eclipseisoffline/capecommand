plugins {
    alias(libs.plugins.multimod)
}

dependencies {
    compileOnly(libs.geyser.base.api)
    compileOnly(libs.geyser.core)
}

multimod.common {
    accessWidenerPath = file("src/main/resources/capecommand.accesswidener")
}
