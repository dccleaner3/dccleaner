// google/re2j 1.8 (BSD, LICENSE) with one fix in Unicode.simpleFold; see README.md. Package renamed to avoid clashing with the original.
plugins {
    `java-library`
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(11)
}
