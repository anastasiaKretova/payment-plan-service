plugins {
	kotlin("jvm") version "2.3.21"
	kotlin("plugin.jpa") version "2.3.21"
	kotlin("plugin.spring") version "2.3.21"
	id("org.springframework.boot") version "4.1.1"
	id("io.spring.dependency-management") version "1.1.7"
	id("org.openapi.generator") version "7.25.0"
}

group = "dev.kretova"
version = "0.0.1-SNAPSHOT"

java {
	toolchain {
		languageVersion = JavaLanguageVersion.of(21)
	}
}

repositories {
	mavenCentral()
}

val openApiSpec = layout.projectDirectory.file("src/main/openapi/payment-plan-service.yaml")
val openApiOutput = layout.buildDirectory.dir("generated/openapi")

dependencies {
	implementation("org.springframework.boot:spring-boot-starter-actuator")
	implementation("org.springframework.boot:spring-boot-starter-data-jpa")
	implementation("org.springframework.boot:spring-boot-starter-flyway")
	implementation("org.springframework.boot:spring-boot-starter-restclient")
	implementation("org.springframework.boot:spring-boot-starter-validation")
	implementation("org.springframework.boot:spring-boot-starter-webmvc")
	implementation("org.flywaydb:flyway-database-postgresql")
	implementation("org.jetbrains.kotlin:kotlin-reflect")
	implementation("tools.jackson.module:jackson-module-kotlin")
	runtimeOnly("org.postgresql:postgresql")
	testImplementation("org.springframework.boot:spring-boot-starter-actuator-test")
	testImplementation("org.springframework.boot:spring-boot-starter-validation-test")
	testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
	testImplementation("org.springframework.boot:spring-boot-testcontainers")
	testImplementation("org.jetbrains.kotlin:kotlin-test-junit5")
	testImplementation("org.testcontainers:testcontainers-junit-jupiter")
	testImplementation("org.testcontainers:testcontainers-postgresql")
	testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

kotlin {
	compilerOptions {
		freeCompilerArgs.addAll("-Xjsr305=strict", "-Xannotation-default-target=param-property")
	}

	sourceSets.named("main") {
		kotlin.srcDir(openApiOutput.map { it.dir("src/main/kotlin") })
	}
}

openApiGenerate {
	generatorName.set("kotlin-spring")
	inputSpec.set(openApiSpec.asFile.absolutePath)
	outputDir.set(openApiOutput.get().asFile.absolutePath)
	apiPackage.set("dev.kretova.paymentplan.generated.api")
	modelPackage.set("dev.kretova.paymentplan.generated.model")
	validateSpec.set(true)
	globalProperties.set(
		mapOf(
			"apis" to "",
			"models" to "",
			"apiDocs" to "false",
			"apiTests" to "false",
			"modelDocs" to "false",
			"modelTests" to "false",
		),
	)
	configOptions.set(
		mapOf(
			"annotationLibrary" to "none",
			"documentationProvider" to "none",
			"generateJsonIncludeAnnotations" to "false",
			"generateJsonSetterNullsAnnotations" to "false",
			"interfaceOnly" to "true",
			"requestMappingMode" to "api_interface",
			"skipDefaultInterface" to "true",
			"useBeanValidation" to "true",
			"useResponseEntity" to "false",
			"useSpringBoot4" to "true",
			"useTags" to "true",
		),
	)
}

tasks.named("compileKotlin") {
	dependsOn(tasks.named("openApiGenerate"))
}

tasks.withType<Test> {
	useJUnitPlatform()

	val colimaSocket = file("${System.getProperty("user.home")}/.colima/default/docker.sock")
	if (System.getenv("DOCKER_HOST").isNullOrBlank() && colimaSocket.exists()) {
		environment("DOCKER_HOST", "unix://${colimaSocket.absolutePath}")
		environment("TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE", "/var/run/docker.sock")
	}
}
