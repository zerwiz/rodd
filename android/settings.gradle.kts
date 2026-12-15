// The Rödd phone shell — one module, no framework.
//
// The whole app is a WebView over the live Rödd page, plus the native powers a page cannot
// have (the microphone, and later the field bubble and the screen). Nothing else is pulled in:
// no AndroidX, no Capacitor, no WebView asset pipeline. Two reasons, both measured in plan 420:
// the page is served by the voice host, not shipped in this repo, so a bundler buys nothing;
// and every native power the later phases need is an ordinary Android component in this app.
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "rodd-android"
include(":app")
