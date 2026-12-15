package com.ziracode.madmovil

/** Reads a JSON fixture from src/test/resources/fixtures. */
object Fixtures {
    fun read(name: String): String =
        requireNotNull(javaClass.classLoader?.getResource("fixtures/$name.json")) { "missing fixture $name" }
            .readText(Charsets.UTF_8)
}
