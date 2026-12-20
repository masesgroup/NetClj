# NetClj

Clojure support for [JCOReflector](https://github.com/masesgroup/JCOReflector): use .NET types from Clojure on the JVM with the usual `deps.edn` / Leiningen workflow.

> Early draft: the API and the project structure are still evolving.

## Artifacts

One artifact per supported .NET runtime, like JCOReflector. Each one brings the matching `jcoreflector_*` artifact as a transitive dependency.

> Note: the JCOReflector jar embeds the JCOBridge runtime as nested files, which the JVM cannot load from the classpath: the runtime must be prepared once and `JCOBridge.jar` added to the classpath. See [Using the runtime](#using-the-runtime).

| Target | Artifact | Maven Central | Clojars |
|:--|:--|:--:|:--:|
| **.NET Framework 4.6.2+** | `com.masesgroup/netclj_net462` | [![Maven Central](https://img.shields.io/maven-central/v/com.masesgroup/netclj_net462.svg?label=Maven%20Central)](https://central.sonatype.com/artifact/com.masesgroup/netclj_net462) | [![Clojars](https://img.shields.io/clojars/v/com.masesgroup/netclj_net462.svg?label=Clojars)](https://clojars.org/com.masesgroup/netclj_net462) |
| **.NET 10** | `com.masesgroup/netclj_net10.0` | [![Maven Central](https://img.shields.io/maven-central/v/com.masesgroup/netclj_net10.0.svg?label=Maven%20Central)](https://central.sonatype.com/artifact/com.masesgroup/netclj_net10.0) | [![Clojars](https://img.shields.io/clojars/v/com.masesgroup/netclj_net10.0.svg?label=Clojars)](https://clojars.org/com.masesgroup/netclj_net10.0) |
| **.NET 11** | `com.masesgroup/netclj_net11.0` | [![Maven Central](https://img.shields.io/maven-central/v/com.masesgroup/netclj_net11.0.svg?label=Maven%20Central)](https://central.sonatype.com/artifact/com.masesgroup/netclj_net11.0) | [![Clojars](https://img.shields.io/clojars/v/com.masesgroup/netclj_net11.0.svg?label=Clojars)](https://clojars.org/com.masesgroup/netclj_net11.0) |

> [!NOTE]
> The snapshots of the artifacts are active: the latest changes can be used before the next release by selecting the `SNAPSHOT` version of the artifact. See [Using NetClj](src/documentation/articles/usage.md#using-the-latest-changes-snapshots).

> [!NOTE]
> This project follows the target framework support of JCOBridge, which in turn follows the Microsoft .NET support lifecycle. Public releases do not take on the maintenance of runtimes that Microsoft no longer supports: when Microsoft ends support for a .NET version, that target is moved to the deprecated artifacts starting with the next JCOBridge release.
> Need a build for a legacy or out-of-support target, or expert help with .NET and JVM™ integration? See [Professional Support Options](src/documentation/articles/support.md).

```clojure
;; deps.edn
{:deps {com.masesgroup/netclj_net10.0 {:mvn/version "0.1.0.0"}}}
```

```clojure
;; Leiningen
[com.masesgroup/netclj_net10.0 "0.1.0.0"]
```

To use a different JCOReflector version, declare `com.masesgroup/jcoreflector_net10.0` explicitly in your project: your declaration wins over the transitive one.

## Using the runtime

The runtime is extracted from the JCOReflector jar into the `runtime` folder of the working directory. These options are available from JCOReflector 2.0.1.0 (see "Preparing the runtime" in its documentation).

```bash
# 1. once: prepare the runtime; it prints the folder (./runtime)
java -cp "$(clojure -Spath | tr ':' '\n' | grep -m1 jcoreflector_)" org.mases.jcobridge.netreflection.JCOReflector -preparedefaultrt

# 2. start the application with JCOBridge.jar in the classpath
clojure -M:runtime -m my.main -preparedefaultrtandrun
```

The `runtime` alias adds `runtime/JCOBridge.jar` to the classpath; it must be defined in the `deps.edn` of the application, and used only after step 1:

```clojure
{:aliases {:runtime {:extra-paths ["runtime/JCOBridge.jar"]}}}
```

The main function must pass its arguments to JCOReflector, through `netclj.NetClj`: JCOReflector interprets `-preparedefaultrtandrun` and the other options:

```clojure
(ns my.main
  (:require [netclj.NetClj :as net]))

(defn -main [& args]
  (net/init args))
```

## Generics

Clojure cannot create the anonymous generic subclass that JCOReflector needs to know the type arguments (`new List_1<T>() {}` in Java), because `proxy` and `gen-class` do not emit the generic `Signature` attribute. `netclj.GenericSupport` generates such a class at runtime:

```clojure
(require '[netclj.GenericSupport :as gen])

;; `super` is a JCOReflector class with a public no-arg constructor,
;; `type-args` the vector of classes used as generic arguments,
;; `impls` (optional) maps method names to the Clojure fns implementing them.
(gen/new-generic super [type-arg] {"Invoke" (fn [x] ...)})
```

## Building

The sources live in `src/jvm`. The reference POM `src/jvm/pom/pom.xml` is the source of truth for versions and dependencies; `deps.edn` has one alias per runtime for development.

The POMs of the frameworks (`pom_<framework>.xml`) are temporary: `generate-poms` creates them from the reference POM (they are ignored by git), and `package-jars` and the deploy use them.

```
cd src/jvm
clj -T:build generate-poms :framework '"net10.0"'  # pom_net10.0.xml (without :framework, all of them)
clj -T:build package-jars :framework '"net10.0"'   # jar, sources and javadoc under target/
clj -M:net10.0:runtime                             # REPL with the net10.0 runtime, after extracting the runtime
```

The version of NetClj is the `<version>` of the reference POM: the workflow `update_version.yaml` changes it.

## Tests

The tests (`tests/jvm`) come from JCOReflector. Each one is a class with a `-main` (`generics.*`, `hierarchy.*`, `mscorlib.*`, `nettest.*`, `refout.*`), AOT-compiled and launched one by one by `.github/workflows/run_jvm_tests.py` following `.github/workflows/jvm_tests.list`. They need a .NET runtime and a JCOBridge license, so they run in CI. `generics.TestSupport` holds the assertions shared by the generics tests.

## Version of JCOReflector

The version of JCOReflector used by the build and by the tests is the property `jcoreflector.version` of `src/jvm/pom/pom.xml`, the reference POM: it is the only place to change (Dependabot updates it). The dependency of the reference POM is the net462 one, because the versions are always published together: `generate-poms` uses the same version for the artifact of every framework. The version can be overridden without touching any file:

```bash
# tests: the build.clj task reads JCOREFLECTOR_VERSION, if not empty, instead of the property
JCOREFLECTOR_VERSION=<version> clojure -T:build classpath :framework '"net10.0"'

# Maven, on the generated POM
mvn -f pom_net10.0.xml -Djcoreflector.version=<version> verify
```

The workflow `build_and_test.yaml`, when started manually, has the input `JCOReflectorVersion` for the same purpose. The aliases of `deps.edn` (`:net462`, `:net10.0`, `:net11.0`) are only for the REPL: `deps.edn` is data and cannot use properties, so the versions of Clojure and JCOReflector are aligned with the reference POM by the workflow `sync_versions.yaml`, which opens a PR when `src/jvm/pom/pom.xml` changes on `master`. Locally: `clojure -T:build sync-deps` (or `check-deps`, which only checks).

## Runtime engine

NetClj is built on JCOReflector, which uses [JCOBridge](https://www.jcobridge.com), and its [features](https://www.jcobridge.com/features/), to obtain many benefits:
* **Cyber-security**: 
  * [JVM™](https://en.wikipedia.org/wiki/Java_virtual_machine) and [CLR, or CoreCLR,](https://en.wikipedia.org/wiki/Common_Language_Runtime) runs in the same process, but are insulated from each other;
  * JCOBridge does not make any code injection into CLR or JVM™;
  * JCOBridge does not use any other communication mechanism than JNI;
  * JVM™ inherently inherits the cyber-security levels of running .NET (CLR);
* **Direct access the CLR from any JVM™ application**:
  * No need to learn new APIs: we try to expose the same .NET APIs in Java™ style;
  * No extra validation cycle: bug fix, improvements, new features are immediately available;
  * Documentation is shared.

> [!NOTE]
> [JCOBridge 2.6.\*](https://www.jcobridge.com) can be used for free without any obligations. A commercial license must be purchased — or the software uninstalled — if you derive direct or indirect income from its usage.

### Supported Versions

**Java:**
- ✅ Java 8 (JRE 1.8.0_161 or later)
- ✅ Java 11 (LTS)
- ✅ Java 17 (LTS)
- ✅ Java 21 (LTS)
- ✅ Java 25 (LTS)

**Note:** Works with Oracle JDK, OpenJDK, Amazon Corretto, Azul Zulu, and other compatible distributions.

**.NET:**
- .NET Framework 4.6.2+
- .NET 10, 11

**Note for Java 8 Users:**
NetClj, through JCOReflector, enables modernization of Java 8 applications by providing access 
to cutting-edge .NET libraries without requiring Java runtime upgrades. Oracle 
Extended Support for Java 8 runs until December 2030.

### JCOBridge resources

Have a look at the following JCOBridge resources:

|JCOBridge | 2.6.* series |
|:---:	|:---:	|
|JCOReflector | > 1.16.* series |
|Release notes|[Link](https://www.jcobridge.com/release-notes/)|
|Community Edition|[Conditions](https://www.jcobridge.com/pricing-25/)|
|Commercial Edition|[Information](https://www.jcobridge.com/pricing-26/)|

Latest release: [![JCOBridge nuget](https://img.shields.io/nuget/v/MASES.JCOBridge)](https://www.nuget.org/packages/MASES.JCOBridge)

## Trademarks & Legal Notice

NetClj is an independent open-source project and is not affiliated with, sponsored by, or endorsed by Cognitect, Inc., Nubank, or Microsoft Corporation.

Clojure is a registered trademark of Cognitect, Inc. .NET is a registered trademark of Microsoft Corporation. All other trademarks are the property of their respective owners.
