import java.time.Instant
import java.time.OffsetDateTime
import java.util.Properties
import java.util.Base64
import java.util.concurrent.TimeUnit

plugins {
	java
	id("org.springframework.boot") version "3.2.5"
	id("io.spring.dependency-management") version "1.1.4"
}
// fast1dev
group = "exotic-app"
version = "v1"

// Commons Compress 1.28 requires newer Commons runtimes than the Spring Boot 3.2 BOM selects.
extra["commons-lang3.version"] = "3.18.0"
extra["commons-codec.version"] = "1.19.0"

java {
	sourceCompatibility = JavaVersion.VERSION_21
}

// Capture the source identity during resource processing, never from a running JVM.
// Docker builds receive these public values explicitly because .git is excluded.
val applicationVersionDirectory = layout.buildDirectory.dir("generated/application-version")
val generateApplicationVersion = tasks.register("generateApplicationVersion") {
	group = "build"
	description = "Captures optional source and build metadata for this application artifact."
	outputs.dir(applicationVersionDirectory)
	outputs.upToDateWhen { false }

	doLast {
		fun supplied(name: String): String? = System.getenv(name)?.trim()?.takeIf { it.isNotEmpty() }
		fun revision(value: String?): String? = value?.lowercase()?.takeIf {
			it.matches(Regex("(?:[a-f0-9]{40}|[a-f0-9]{64})"))
		}
		fun timestamp(value: String?): String? = try {
			value?.let { OffsetDateTime.parse(it).toInstant().toString() }
		} catch (_: java.time.DateTimeException) {
			null
		}
		fun number(value: String?): String? = value?.takeIf { it.matches(Regex("[1-9][0-9]{0,19}")) }
		fun commitMessage(value: String?): String? {
			if (value == null || value.length > 8192) return null
			val message = value.replace("\r\n", "\n").replace('\r', '\n').trim()
			return message.takeIf { it.isNotEmpty() && it.none { character ->
				(character.code < 32 && character != '\t' && character != '\n') || character.code == 127
			} }
		}
		fun decodedCommitMessage(value: String): String? = try {
			if (value.length > 43692) null else commitMessage(String(Base64.getDecoder().decode(value), Charsets.UTF_8))
		} catch (_: IllegalArgumentException) {
			null
		}
		fun git(vararg arguments: String): String? {
			var process: Process? = null
			var output: File? = null
			return try {
				temporaryDir.mkdirs()
				output = File.createTempFile("version-git-", ".txt", temporaryDir)
				val command = ProcessBuilder(listOf("git") + arguments)
					.directory(rootDir)
					.redirectError(ProcessBuilder.Redirect.DISCARD)
					.redirectOutput(output)
				// A reused daemon can inherit only part of Git's indexed environment config.
				// Drop that malformed override for this read-only subprocess; preserve config files.
				val gitEnvironment = command.environment()
				val configCount = gitEnvironment["GIT_CONFIG_COUNT"]?.toIntOrNull()
				val incompleteConfig = if (configCount == null) {
					gitEnvironment.containsKey("GIT_CONFIG_COUNT")
				} else {
					configCount < 0 || (0 until configCount).any {
						!gitEnvironment.containsKey("GIT_CONFIG_KEY_$it") || !gitEnvironment.containsKey("GIT_CONFIG_VALUE_$it")
					}
				}
				if (incompleteConfig) gitEnvironment.keys.removeIf {
					it == "GIT_CONFIG_COUNT" || it.matches(Regex("GIT_CONFIG_(?:KEY|VALUE)_[0-9]+"))
				}
				process = command.start()
				if (process.waitFor(3, TimeUnit.SECONDS) && process.exitValue() == 0) {
					if (output.length() > 65536) null else output.readText(Charsets.UTF_8).trim()
				} else {
					logger.info("Version metadata: Git lookup did not complete successfully.")
					null
				}
			} catch (_: InterruptedException) {
				Thread.currentThread().interrupt()
				null
			} catch (failure: Exception) {
				logger.info("Version metadata: Git lookup unavailable ({}).", failure.javaClass.simpleName)
				null
			} finally {
				process?.destroyForcibly()
				output?.delete()
			}
		}

		val gitRevision = revision(git("rev-parse", "--verify", "HEAD"))
		val sourceRevision = revision(supplied("EXOTIC_SOURCE_REVISION") ?: gitRevision)
		val committedAt = timestamp(supplied("EXOTIC_SOURCE_COMMITTED_AT")
			?: sourceRevision?.let { git("show", "-s", "--format=%cI", it) })
		val encodedMessage = if (supplied("EXOTIC_SOURCE_REVISION")?.lowercase() == sourceRevision) {
			supplied("EXOTIC_SOURCE_COMMIT_MESSAGE_BASE64")
		} else null
		val sourceMessage = sourceRevision?.let {
			if (encodedMessage != null) decodedCommitMessage(encodedMessage)
			else commitMessage(git("show", "-s", "--format=%B", it))
		}
		val dirty = supplied("EXOTIC_SOURCE_DIRTY")?.let {
			it.takeIf { value -> value == "true" || value == "false" }
		} ?: if (supplied("EXOTIC_SOURCE_DIRTY") == null && sourceRevision != null && sourceRevision == gitRevision) {
			git("status", "--porcelain", "--untracked-files=normal")?.let { it.isNotEmpty().toString() }
		} else null
		val origin = (supplied("EXOTIC_VERSION_ORIGIN") ?: if (gitRevision != null) "manual" else "unknown")
			.takeIf { it in setOf("github-actions", "development", "manual", "unknown") } ?: "unknown"
		val values = mapOf(
			"origin" to origin,
			"revision" to sourceRevision,
			"commitMessage" to sourceMessage,
			"committedAt" to committedAt,
			"builtAt" to timestamp(supplied("EXOTIC_BUILT_AT") ?: Instant.now().toString()),
			"dirty" to dirty,
			"ciRunNumber" to number(supplied("EXOTIC_CI_RUN_NUMBER")),
			"ciRunId" to number(supplied("EXOTIC_CI_RUN_ID")),
			"ciRunAttempt" to number(supplied("EXOTIC_CI_RUN_ATTEMPT")),
			"buildRunId" to number(supplied("EXOTIC_BUILD_RUN_ID")),
			"buildRunAttempt" to number(supplied("EXOTIC_BUILD_RUN_ATTEMPT"))
		)
		val destination = applicationVersionDirectory.get().file("META-INF/exotic-version.properties").asFile
		destination.parentFile.mkdirs()
		val metadata = Properties()
		values.forEach { (key, value) -> value?.let { metadata.setProperty(key, it) } }
		destination.outputStream().use { metadata.store(it, "Generated artifact identity; optional public metadata only.") }
	}
}

tasks.processResources {
	from(generateApplicationVersion)
}

tasks.register("versionInfo") {
	group = "help"
	description = "Prints the last processed build snapshot without rebuilding it or inspecting live Git state."
	doLast {
		val snapshot = layout.buildDirectory.file("resources/main/META-INF/exotic-version.properties").get().asFile
		val metadata = Properties()
		try {
			if (snapshot.isFile) snapshot.inputStream().use { metadata.load(it) }
		} catch (_: Exception) {
			metadata.clear()
		}
		println("Backend: last processed build snapshot (a running JVM may still use an earlier build).")
		if (metadata.isEmpty()) println("Metadata unavailable. Run build or bootRun to generate a snapshot.")
		listOf("origin", "revision", "commitMessage", "committedAt", "builtAt", "dirty", "ciRunNumber", "ciRunId",
			"ciRunAttempt", "buildRunId", "buildRunAttempt").forEach { key ->
			println("$key=${metadata.getProperty(key) ?: "unavailable"}")
		}
	}
}

configurations {
	compileOnly {
		extendsFrom(configurations.annotationProcessor.get())
	}
}

repositories {
	mavenCentral()
}

dependencies {
	implementation("org.springframework.boot:spring-boot-starter-data-jpa")
	implementation("org.springframework.boot:spring-boot-starter-security")
	implementation("org.springframework.boot:spring-boot-starter-web")
	implementation("org.springframework.session:spring-session-core")


	// added for endpoint that implements bulk load reading uploaded excel file
	implementation("org.apache.poi:poi-ooxml:5.4.0")
	implementation("org.apache.commons:commons-compress:1.28.0")

	implementation("org.postgresql:postgresql")

	// Flyway for database migrations (PostgreSQL support included in flyway-core 9.x)
	implementation("org.flywaydb:flyway-core")

	implementation("org.springframework.boot:spring-boot-starter-validation")
	implementation("com.googlecode.owasp-java-html-sanitizer:owasp-java-html-sanitizer:20260313.1")

	compileOnly("org.projectlombok:lombok")
	//runtimeOnly("com.mysql:mysql-connector-j") // ya no uso mysql sino postgres pq es la disponible en render
	annotationProcessor("org.projectlombok:lombok")
	testImplementation("org.springframework.boot:spring-boot-starter-test")
	testImplementation("org.springframework.security:spring-security-test")
	testImplementation("org.testcontainers:junit-jupiter:1.20.4")
	testImplementation("org.testcontainers:postgresql:1.20.4")

	// Added line for Spring Boot DevTools
	developmentOnly("org.springframework.boot:spring-boot-devtools")

	// for email sending capabilities
	implementation("org.springframework.boot:spring-boot-starter-mail")
	// Dedicated HTML email renderer; no Spring MVC view resolver.
	implementation("org.thymeleaf:thymeleaf:3.1.7.RELEASE")

	// para escanear las clases, se usa en backend endpoins information
	implementation("org.reflections:reflections:0.10.2")

	// for PDF generation
	implementation("com.itextpdf:itextpdf:5.5.13.3")
	implementation("com.itextpdf:layout:7.2.5")
	implementation("com.itextpdf:kernel:7.2.5")

	// JWT dependencies for secure authentication
	implementation("io.jsonwebtoken:jjwt-api:0.11.5")
	runtimeOnly("io.jsonwebtoken:jjwt-impl:0.11.5")
	runtimeOnly("io.jsonwebtoken:jjwt-jackson:0.11.5")

	// Argon2 password hashing
	implementation("org.bouncycastle:bcprov-jdk15on:1.70")

	// Jackson module for Java 8 date/time types
	implementation("com.fasterxml.jackson.datatype:jackson-datatype-jsr310")


        // Dependencias JAXB eliminadas: ya no se consultan datos externos para la TRM
	
}


// tambien como ya no usare multicontainer app, posiblemente estos task aca abajo ya no sean necesarios pero
// igual los dejo de referencia.

tasks.withType<Test> {
	useJUnitPlatform()
}

tasks.register<Test>("transaccionesAlmacenLocalTest") {
	group = "verification"
	description = "Runs the local integration suite that protects the frontend TransaccionesAlmacen module."
	testClassesDirs = sourceSets.test.get().output.classesDirs
	classpath = sourceSets.test.get().runtimeClasspath
	shouldRunAfter(tasks.test)
	useJUnitPlatform {
		includeTags("transacciones-almacen-local")
	}
}

tasks.register<JavaExec>("buildWithoutTest") {
	group = "build"
	description = "Builds the project excluding tests"

	mainClass.set("org.gradle.wrapper.GradleWrapperMain")
	classpath = files("gradle/wrapper/gradle-wrapper.jar")
	args = listOf("build", "-x", "test")
}

tasks.register<Copy>("generateTargetJar") {
	dependsOn("buildWithoutTest")

	doFirst{
		delete(file("target/app.jar"))
	}

	from("build/libs") {
		include("*.jar")
		rename { "app.jar" }
	}
	into("target")
	duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}
