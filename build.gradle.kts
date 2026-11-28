plugins {
    java
    id("org.springframework.boot") version "3.5.0"
    id("io.spring.dependency-management") version "1.1.7"
}

group = "com.altavista"
version = "0.1.0"

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

repositories {
    mavenCentral()
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webflux")
    implementation("org.springframework.boot:spring-boot-starter-data-r2dbc")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-oauth2-resource-server")
    implementation("io.github.resilience4j:resilience4j-circuitbreaker:2.2.0")
    implementation("io.github.resilience4j:resilience4j-reactor:2.2.0")
    runtimeOnly("io.r2dbc:r2dbc-h2")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("io.projectreactor:reactor-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// Valores solo para desarrollo local y pruebas; en cualquier otro entorno vienen de variables de entorno.
val devEnv = mapOf(
    "JWT_SECRET" to "dev-only-secret-change-me-0123456789abcdef",
    "DOCUMENT_ENCRYPTION_KEY" to "ZGV2LW9ubHktMzItYnl0ZS1rZXktZm9yLWFlcy0yNTY="
)

tasks.withType<Test> {
    useJUnitPlatform()
    devEnv.forEach { (k, v) -> if (System.getenv(k) == null) environment(k, v) }
}

tasks.bootRun {
    devEnv.forEach { (k, v) -> if (System.getenv(k) == null) environment(k, v) }
}
