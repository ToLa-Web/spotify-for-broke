package com.sonora.music.backend

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication

@SpringBootApplication
@ConfigurationPropertiesScan
class SonoraBackendApplication

fun main(args: Array<String>) {
    runApplication<SonoraBackendApplication>(*args)
}
