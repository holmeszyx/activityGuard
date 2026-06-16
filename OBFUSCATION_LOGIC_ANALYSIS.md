# ActivityGuard: Android Component Obfuscation Logic Analysis

## Project Overview
**activityGuard** is a comprehensive solution for obfuscating Android's four major components (Activity, Service, Application, and Content Provider) and custom Views. It prevents reverse engineering by renaming component class names while maintaining app functionality.

## Core Problem
- Android's four major components are exposed as plain text in `AndroidManifest.xml` and code
- The Android framework uses reflection to instantiate these components at runtime
- Standard R8/Proguard obfuscation cannot be applied to these components (they must remain available for reflection)
- Solution: Modify manifests and layout files before R8 execution, then update class bytecode accordingly

---

## High-Level Architecture

### Build Process Integration
The plugin supports multiple AGP (Android Gradle Plugin) versions:
- AGP 8.7.0+: `ActivityGuardPlugin87`
- AGP 8.6.0+: `ActivityGuardPlugin86`
- AGP 7.4.0+: `ActivityGuardPlugin74`

The plugin registers custom Gradle tasks that execute at specific stages of the build pipeline.

---

## Detailed Logic Flow

### 1. **AAB (Android App Bundle) Obfuscation Pipeline**

```
Build Start
    ↓
Generate aapt_rules.txt (by AGP)
    ↓
[ActivityGuardBundleTask]
├── Input: aapt_rules.txt + bundled-res.aab
├── HandleAaptProguardFile: Parse & Generate Class Mappings
│   ├── Read existing mapping.txt (for incremental obfuscation)
│   ├── Extract class names from aapt_rules.txt using regex: `-keep class ([\w\.]+) \{`
│   ├── Generate obfuscated names using ObfuscatorUtil
│   ├── Apply whitelist filters (androidx.*, android.*, com.google.*)
│   └── Save class mapping to mapping.txt
│
├── HandleBundleResFile: Modify Bundle Resources
│   ├── Extract bundled-res.aab (ZIP format)
│   ├── Process AndroidManifest.xml:
│   │   ├── Find all <activity>, <service>, <application>, <provider> tags
│   │   ├── Replace "name" attributes with obfuscated class names
│   │   └── Mark classes as "in use" (isUse = true)
│   │
│   ├── Process layout/*.xml files:
│   │   ├── Find custom View classes
│   │   ├── Replace element names with obfuscated names
│   │   └── Update all references
│   │
│   └── Repackage modified resources into bundled-res.aab
│
└── Output: Modified bundled-res.aab with updated manifests
    ↓
R8 Obfuscation (standard Proguard)
    ├── Processes keep rules with updated class names
    ├── Retains obfuscated class references
    ↓
[ActivityGuardClassTask]
├── Input: All compiled .class files (from JARs and directories)
├── ASM Bytecode Transformation:
│   ├── Create AsmReMapper with class mapping
│   ├── For each .class file:
│   │   ├── ClassReader: Parse bytecode
│   │   ├── MyClassRemapper: Apply transformation
│   │   │   ├── Update class name in constant pool
│   │   │   ├── Update all references (fields, methods, parameters)
│   │   │   ├── Update inner class references (ClassName$InnerName)
│   │   │   ├── Update _ViewBinding references
│   │   │   └── Handle descriptor strings (Lcom/example/Class; format)
│   │   └── ClassWriter: Generate modified bytecode
│   └── Aggregate all modified classes
└── Output: Modified classes.jar with renamed classes
    ↓
Packaging & Final APK/AAB
```

### 2. **APK Obfuscation Pipeline**

```
Build Start
    ↓
R8 Obfuscation
    ↓
[ActivityGuardApkTask]
├── Input: Compiled APK
├── APK to Bundle Conversion:
│   ├── Use aapt2 daemon to convert APK → protobuf bundle format
│   ├── Unzip bundle and process files:
│   │   ├── AndroidManifest.xml: Replace component class names
│   │   ├── layout/*.xml: Replace custom View names
│   │   └── resources.pb: Copy unchanged
│   │
│   └── Bundle to APK Conversion:
│       └── Use aapt2 daemon to convert protobuf bundle → final APK
│
└── Output: Final obfuscated APK
```

---

## Key Components & Logic Flow

### 1. **ObfuscatorUtil** (`util/ObfuscatorUtil.kt`)

**Purpose**: Generate obfuscated class and package names using deterministic algorithm

**Key Data Structures**:
```kotlin
dirMapping: Map<String, String>          // Original dir → Obfuscated dir
dirAndClassList: Map<String, Map<String, String>>  // dir → (name → obfuscatorName)
```

**Name Generation Algorithm**:

```
1. Parse class name into directory and simple name:
   Example: "com/example/Activity" → dir="com/example", name="Activity"

2. For directory obfuscation (if in changePackageList):
   - Generate unique N-character name from dirNameCharPool ("abcdefghijklmnopqrstuvwxyz")
   - Ensure uniqueness across all directories
   - Use counter-based generation (like base-26 encoding)

3. For class name obfuscation:
   - Generate unique N-character name from classNameCharPool ("abcdefghijklmnopqrstuvwxyz0123456789")
   - Ensure uniqueness within same directory
   - Use incremental counter per directory

4. Return combined obfuscated name:
   Example: "com/example/Activity" → "ab/cd/a" (if packages and classes obfuscated)
```

**Name Generation Formula**:
```kotlin
fun generateName(counter: Int, minLength: Int, charset: String): String
    - counter: unique ID per name
    - minLength: minimum characters to generate
    - charset: character pool for obfuscation
    
Example with charset="abcdefg" (7 chars), counter=0, minLength=1:
    - Returns first valid Java identifier from charset
    - If 'a', returns "a"
    - If not, returns "c_a" (prefix to ensure valid identifier)
```

### 2. **HandleAaptProguardFile** (`handle/HandleAaptProguardFile.kt`)

**Purpose**: Parse Proguard rules and generate class name mappings

**Process**:
```
1. Read existing mapping.txt (for incremental obfuscation)
   - Format: "original_class → obfuscated_class"
   - Ensures consistent names across builds

2. Parse aapt_rules.txt:
   - Extract lines matching: -keep class ([\w\.]+) {
   - Examples: -keep class com.example.MainActivity {

3. For each extracted class:
   a. Check if already in mapping.txt → reuse obfuscated name
   b. Check if in whitelist → skip obfuscation
   c. Generate new obfuscated name via ObfuscatorUtil
   
4. Apply whitelist filters:
   - Exclude: androidx.*, android.*, com.google.*
   - Exclude: User-defined whitelist patterns
   - Support wildcard patterns: *, ?, +

5. Save mapping.txt with filtered classes
```

**Whitelist Pattern Matching**:
```kotlin
Patterns support wildcards:
    "*" → matches any characters (.*  in regex)
    "?" → matches single character (.?  in regex)
    "+" → matches one+ characters (.+  in regex)

Example: "com.example.*" matches all classes in com.example package
```

### 3. **HandleBundleResFile** (`handle/HandleBundleResFile.kt`)

**Purpose**: Modify bundle resource files (AndroidManifest.xml, layout files)

**Process**:
```
1. Open bundled-res.aab as ZIP file

2. For each entry:
   
   a. resources.pb:
      - Binary protobuf file
      - Copy unchanged (resource IDs remain same)
   
   b. res/layout/*.xml:
      - Parse as protobuf XmlNode
      - changeXmlNodeName():
        * Find custom View class nodes
        * Replace element.name with obfuscated name
        * Mark class as isUse=true
      - Recursively process child elements
      - Write modified XML back
   
   c. AndroidManifest.xml:
      - Parse as protobuf XmlNode
      - changeXmlNodeAttribute():
        * Find <activity>, <service>, <application>, <provider> nodes
        * Find "name" attribute in each
        * Replace attribute value with obfuscated class name
        * Recursively process child elements
      - Write modified XML back
   
   d. Other files:
      - Copy unchanged

3. Repackage all files into new bundled-res.aab
   - Use JarFlinger for efficient ZIP creation
   - Replace original bundle with modified version
```

**XML Structure Example**:
```
Original AndroidManifest.xml:
<activity android:name="com.example.MainActivity" />

After Obfuscation:
<activity android:name="ab/cd" />
```

### 4. **HandleApkResFile** (`handle/HandleApkResFile.kt`)

**Purpose**: Modify APK resource files (similar to bundle, but in final APK)

**Process**:
```
1. Convert APK → Protobuf bundle using aapt2 daemon
   - aapt2 convert --proto input.apk output.pb

2. Process as bundle (extract, modify, repackage)
   - Same process as HandleBundleResFile

3. Convert Protobuf bundle → Final APK using aapt2 daemon
   - aapt2 convert --proto-to-apk input.pb output.apk
```

### 5. **HandleClassFile** (`handle/HandleClassFile.kt`)

**Purpose**: Transform bytecode of all compiled classes

**Process**:
```
1. Collect all class files:
   - From input JAR files
   - From output directories

2. For each class file:
   a. Parse bytecode with ClassReader (ASM library)
   
   b. Create ClassWriter with COMPUTE_MAXS flag
   
   c. Create MyClassRemapper with AsmReMapper:
      - Maps original class names → obfuscated names
      - Handles all references in bytecode
   
   d. Accept visitor pattern to transform bytecode:
      - ClassReader walks bytecode structure
      - MyClassRemapper intercepts all class references
      - ClassWriter outputs modified bytecode
   
   e. Write modified bytecode to output JAR

3. Package all transformed classes into output JAR
```

### 6. **AsmReMapper** (`asm/AsmReMapper.kt`)

**Purpose**: ASM Remapper that handles all class name transformations in bytecode

**Transformation Rules**:

```
1. Input Detection:
   - If name starts with "L" → Java class descriptor (e.g., "Lcom/example/Class;")
   - If starts with "(" → Method descriptor
   - If starts with "[" → Array type descriptor
   - If starts with "<" → Special markers
   - Otherwise → Plain class name

2. For Descriptors (e.g., "Lcom/example/Class;"):
   - Use regex to find pattern: L([path])([classname])
   - Transform path if package obfuscation enabled
   - Transform classname using mapping
   - Return: L[newpath][newname]
   
   Example:
   - Input: Lcom/example/MyClass;
   - Regex captures: path="com/example/", name="MyClass"
   - After mapping: Lhj/lk/a;

3. For Plain Names (split by "$" for inner classes):
   - com/example/Activity → lookup mapping → hj/lk/a
   - com/example/Activity$Inner → split and map each part
     * com/example/Activity → hj/lk/a
     * Inner → b
     * Result: hj/lk/a$b

4. Special Handling:
   
   a. _ViewBinding classes (Data Binding generated):
      - MyClass_ViewBinding → generate obfuscated name for MyClass
      - Return: obfuscated_name + "_ViewBinding"
   
   b. In otherClassList (extra classes to obfuscate):
      - Dynamically generate obfuscated names if not in mapping
      - Add to classMapping for consistency
   
   c. Whitelist/Android framework classes:
      - Return unchanged (no obfuscation)

5. Apply Whitelist/Blacklist Patterns:
   - whitePatterns: Classes NOT to obfuscate
   - obfuscatorPatterns: Extra classes to obfuscate
   - Pattern matching supports wildcards (*, ?, +)
```

---

## Class Mapping Flow

### Mapping File Format (`mapping.txt`)

```
# Generated class mappings
original/class/Name → obfuscated/class/Name

# Generated package mappings
original/package → obfuscated/package

Examples:
com/example/MainActivity → abc/def/a
com/example/Service → abc/def/b
com → abc
example → def

# Format (with dots instead of slashes for readability):
com.example.MainActivity → abc.def.a
com.example.Service → abc.def.b
```

### Incremental Obfuscation Strategy

```
Build 1:
- Empty mapping.txt
- Generate new obfuscated names
- Save to mapping.txt
- Result: com/example/Activity → abc/def/a

Build 2:
- Read mapping.txt (com/example/Activity → abc/def/a)
- Reuse same obfuscated name
- Ensures consistency across builds
- Note: Can delete mapping.txt to generate new names

Build 3 (after clean):
- mapping.txt deleted
- Generate fresh obfuscated names
- Useful for different app versions (e.g., skin packs)
```

---

## Detailed Task Execution Order

### For AAB Build:

```
1. Gradle processes resources with aapt2
   └─ Generates aapt_rules.txt (keep rules for components)

2. ActivityGuardBundleTask (executes before R8)
   ├─ HandleAaptProguardFile.getClassMapping()
   │  ├─ Reads mapping.txt (if exists)
   │  ├─ Extracts classes from aapt_rules.txt
   │  └─ Generates obfuscated mappings
   │
   ├─ HandleBundleResFile.obfuscatorRes()
   │  ├─ Unzips bundled-res.aab
   │  ├─ Modifies AndroidManifest.xml
   │  ├─ Modifies layout/*.xml files
   │  └─ Repackages modified bundle
   │
   └─ HandleAaptProguardFile.replaceProguardFile()
      ├─ Updates aapt_rules.txt with obfuscated names
      └─ Saves mapping.txt

3. R8 Obfuscation (standard Android process)
   └─ Uses updated keep rules with obfuscated class names

4. ActivityGuardClassTask (executes after R8, on compiled classes)
   ├─ HandleClassFile.chaneClassFile()
   │  ├─ Processes all JAR files
   │  ├─ Processes all output directories
   │  └─ Transforms class bytecode using ASM
   │
   └─ Updates mapping.txt with any new classes
```

### For APK Build:

```
1. R8 Obfuscation (standard Android process)
   └─ Creates intermediate obfuscated classes

2. ActivityGuardApkTask (executes on final APK)
   ├─ Convert APK → Protobuf bundle (aapt2)
   ├─ HandleApkResFile.obfuscatorRes()
   │  ├─ Modifies AndroidManifest.xml
   │  ├─ Modifies layout/*.xml files
   │  └─ Repackages modified resources
   └─ Convert Protobuf bundle → Final APK (aapt2)

3. ActivityGuardClassTask (parallel with above)
   └─ Same bytecode transformation as AAB
```

---

## Configuration Options

### Plugin Configuration (`ActivityGuardExtension`)

```kotlin
actGuard {
    // Enable/disable obfuscation
    isEnable = true
    
    // Classes NOT to obfuscate (whitelist)
    whiteClassList = setOf(
        "com.example.KeepClass",
        "com.example.*",  // Pattern matching supported
    )
    
    // Extra classes to obfuscate (not in manifests)
    otherClassList = setOf(
        "com.example.ViewModel.*",
    )
    
    // Packages to obfuscate (change package names)
    changePackageList = setOf(
        "com.example.vm.*",
    )
    
    // Characters for class name obfuscation (default: alphanumeric)
    classNameCharPool = "abcdefghijklmnopqrstuvwxyz0123456789"
    
    // Characters for package name obfuscation (default: lowercase)
    dirNameCharPool = "abcdefghijklmnopqrstuvwxyz"
}
```

---

## Security Benefits

### 1. **Anti-Reverse Engineering**
- Component names no longer visible in manifests
- Bytecode references point to obfuscated names
- Attacker cannot easily map back to original functionality

### 2. **Reduced Detection**
- Unique obfuscated names per build
- Difficult to recognize same app across versions
- Helps avoid app store detection (e.g., multiple "skins")

### 3. **Protected Execution Flow**
- Custom Views obfuscated in layout files
- Service/Provider implementations hidden
- Application lifecycle components obscured

---

## Important Constraints

1. **R8 Minification Required**
   - Project must have `minifyEnabled = true`
   - Plugin relies on aapt2-generated keep rules

2. **Class References in Keep Rules**
   - Activities, Services, Providers must be registered in manifest
   - aapt2 automatically generates keep rules for these

3. **Mapping File Management**
   - mapping.txt should be version controlled or backed up
   - Deleting enables fresh obfuscation for new versions
   - Inconsistent mappings may cause issues

4. **Data Binding Compatibility**
   - Automatically handles _ViewBinding classes
   - Applies obfuscation consistently

5. **Inner Classes**
   - Format preserved (e.g., Activity$InnerClass)
   - Each part obfuscated independently

---

## Example Transformation

### Input Application

```kotlin
// AndroidManifest.xml
<activity android:name="com.example.MainActivity" />
<service android:name="com.example.MyService" />

// res/layout/activity_main.xml
<com.example.CustomView android:id="@+id/custom" />

// MainActivity.java
public class MainActivity extends AppCompatActivity { }

// MyService.java
public class MyService extends Service { }

// CustomView.java
public class CustomView extends View { }
```

### After Obfuscation

```kotlin
// Modified AndroidManifest.xml
<activity android:name="ab/cd/e" />
<service android:name="ab/cd/f" />

// Modified res/layout/activity_main.xml
<ab/cd/g android:id="@+id/custom" />

// Obfuscated class bytecode
// MainActivity → ab.cd.e (in bytecode constant pool)
// MyService → ab.cd.f
// CustomView → ab.cd.g

// mapping.txt
com.example.MainActivity → ab.cd.e
com.example.MyService → ab.cd.f
com.example.CustomView → ab.cd.g
com → ab
example → cd
```

---

## Summary

**ActivityGuard** provides a complete solution for Android component obfuscation by:

1. **Parsing** component declarations from Proguard rules
2. **Generating** deterministic obfuscated names with collision avoidance
3. **Modifying** resource files (manifests and layouts) before R8
4. **Transforming** bytecode using ASM to update all class references
5. **Maintaining** consistency across builds with mapping files

The approach cleverly works around R8's limitation by modifying the input (manifests) before obfuscation, then updating the bytecode afterward, ensuring the Android framework can still find and instantiate components while their identities remain hidden.
