# Overview

This document outlines development conventions for the **activityGuard** project—a Gradle plugin for obfuscating Android components (Activities, Services, Applications, Providers) and custom Views.

For detailed information on the obfuscation logic, architecture, and implementation, see [OBFUSCATION_LOGIC_ANALYSIS.md](./OBFUSCATION_LOGIC_ANALYSIS.md).

# Build & Testing

- Do not run Gradle builds/tests by default after coding changes.
- Only run Gradle tasks if the user explicitly asks for testing/build verification.
- Always use the Gradle wrapper and `--no-daemon`:
  - Windows: `gradlew.bat <task> --no-daemon`
  - macOS/Linux: `./gradlew <task> --no-daemon`

## Plugin Testing

- For gradle plugin changes, build/test using: `./gradlew publishToMavenLocal --no-daemon`
- Test the plugin in the app module after publishing locally

# Development Conventions & Patterns

## Kotlin Gradle Plugin Standards

- Use Kotlin DSL for all build scripts (`.kts` files preferred over Groovy)
- Keep plugin architecture modular with separate task classes
- Avoid hardcoding values; expose configurable extension properties
- Follow Gradle API conventions for task inputs/outputs with `@Input`, `@InputFile`, `@OutputFile` annotations

## ASM & Bytecode Manipulation

- Use ASM library for bytecode transformation
- Always create `ClassReader` with `ClassReader.EXPAND_FRAMES` flag
- Use `ClassWriter` with `ClassWriter.COMPUTE_MAXS` for automatic frame calculation
- Implement `Remapper` pattern for class name mapping across bytecode

## XML & Resource Handling

- Use protobuf format for AndroidManifest.xml and resource files (aapt2)
- Parse/modify XML using protobuf builders (toBuilder pattern)
- Handle recursive XML element processing for nested structures

## Naming & Obfuscation Logic

- Maintain consistency with mapping files across builds (mapping.txt format)
- Use deterministic name generation algorithms (avoid random/non-reproducible output)
- Support pattern matching for whitelist/blacklist (wildcards: *, ?, +)
- Ensure generated names are valid Java identifiers

# Project Structure

- `plugin_main/`: Main plugin entry point and version detection
- `plugin_common/`: Shared logic across AGP versions
- `plugin_agp_v7x/`, `plugin_agp_v86/`, `plugin_agp_v87/`: AGP version-specific implementations
- `app/`: Example application demonstrating plugin usage
