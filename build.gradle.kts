plugins {
    kotlin("jvm") version "1.9.0"
    application
}

group = "org.example"
version = "1.0-SNAPSHOT"

repositories {
    mavenCentral()
}

dependencies {
    testImplementation(kotlin("test"))
    // 添加USB4Java库用于USB通信
    implementation("org.usb4java:usb4java:1.3.0")
    implementation("org.usb4java:usb4java-javax:1.3.0")
    // 添加commons-codec用于十六进制转换
    implementation("commons-codec:commons-codec:1.15")
}

tasks.test {
    useJUnitPlatform()
}

kotlin {
    jvmToolchain(17) // 改为17，这是一个稳定的LTS版本
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}