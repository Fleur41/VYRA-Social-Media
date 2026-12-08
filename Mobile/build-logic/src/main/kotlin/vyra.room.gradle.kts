plugins {
    id("com.google.devtools.ksp")
    id("androidx.room")
}

room { schemaDirectory("$projectDir/schemas") }

dependencies {
    "api"(lib("room-runtime"))
    "implementation"(lib("room-ktx"))
    "implementation"(lib("room-paging"))
    "ksp"(lib("room-compiler"))
}
