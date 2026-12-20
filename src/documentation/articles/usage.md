---
title: Using NetClj
_description: How to add the NetClj artifacts to a project, how to prepare and initialize the runtime, and how to use the .NET classes from Clojure.
---

# Using NetClj

This article covers the three things needed to work with NetClj: using the artifacts published on Maven Central, preparing and initializing the runtime, and using the .NET classes from Clojure.

## Using the artifacts published on Maven Central

NetClj publishes one artifact for each .NET flavor, all in the `com.masesgroup` group. They differ only in the artifact id, like the [JCOReflector](https://jcoreflector.masesgroup.com/) artifacts they depend on:

| .NET flavor | Artifact id | Maven Central |
|:---|:---|:--:|
| .NET Framework (Windows only) | `netclj_net462` | [![Maven Central](https://img.shields.io/maven-central/v/com.masesgroup/netclj_net462.svg?label=Maven%20Central)](https://central.sonatype.com/artifact/com.masesgroup/netclj_net462) |
| .NET 10 | `netclj_net10.0` | [![Maven Central](https://img.shields.io/maven-central/v/com.masesgroup/netclj_net10.0.svg?label=Maven%20Central)](https://central.sonatype.com/artifact/com.masesgroup/netclj_net10.0) |
| .NET 11 | `netclj_net11.0` | [![Maven Central](https://img.shields.io/maven-central/v/com.masesgroup/netclj_net11.0.svg?label=Maven%20Central)](https://central.sonatype.com/artifact/com.masesgroup/netclj_net11.0) |

With the Clojure CLI, add the dependency for the flavor you want to use to `deps.edn`:

```clojure
{:deps {com.masesgroup/netclj_net10.0 {:mvn/version "0.1.0.0"}}}
```

and with Leiningen:

```clojure
[com.masesgroup/netclj_net10.0 "0.1.0.0"]
```

To work with another framework, change only the artifact id. The Clojure code does not change, as long as the classes it uses exist in the framework you selected.

> [!NOTE]
> The version shown above is the one of this article when it was written. The Maven Central badge in the table shows the latest one.

A few things to know:

- Each artifact brings, as a transitive dependency, the JCOReflector artifact of the same flavor: it contains the classes that wrap the .NET types and the JCOBridge runtime. The runtime must be prepared before the first use, see [Preparing the runtime](#preparing-the-runtime).
- The minimum Java version is Java 8, and a .NET runtime matching the artifact must be available on the machine.
- JCOBridge has its own licensing, independent of the MIT license of NetClj and JCOReflector: [JCOBridge 2.6.\*](https://www.jcobridge.com) can be used for free without any obligations. A commercial license must be purchased — or the software uninstalled — if you derive direct or indirect income from its usage.

### Using the latest changes (snapshots)

The snapshots of the artifacts are published before each release: use the `-SNAPSHOT` version of the artifact and add the snapshot repository to the project. Snapshots are not published on Maven Central.

```clojure
{:mvn/repos {"central-snapshots" {:url "https://central.sonatype.com/repository/maven-snapshots/"}}
 :deps {com.masesgroup/netclj_net10.0 {:mvn/version "0.2.0.0-SNAPSHOT"}}}
```

> [!WARNING]
> A snapshot can change at any time and it is not meant for production use.

## Initializing the runtime

The main function of the application passes its command-line arguments to JCOReflector:

```clojure
(ns my.main
  (:require [netclj.NetClj :as net])
  (:import [system Console]))

(defn -main [& args]
  (net/init args)
  (Console/WriteLine "Hello from .NET"))
```

Once the runtime files are available (see below), no other initialization is needed. JCOReflector starts everything the first time a reflected class is used: at that moment it initializes JCOBridge, which loads the CLR in the same process, and then serves every following request.

`netclj.NetClj/init` forwards the arguments to `JCOReflector.init` (calling it directly is equivalent), which stores the command-line arguments, handed to JCOBridge when the runtime initializes, and interprets the options it knows (`-debug`, `-logging`, `-logfilename`, `-instancebyassembly`, `-path`, `-scopedon`, `-scopedonversion` and the `-prepare...` ones). The call must come before the first use of a reflected class. The options are described in [Using JCOReflector](https://jcoreflector.masesgroup.com/articles/usage.html).

## Preparing the runtime

The JCOBridge runtime is embedded in the JCOReflector jar as a set of files (`JCOBridge.jar`, the native libraries, ...) that the JVM cannot load from the classpath. They must be extracted to a folder, and `JCOBridge.jar` must be in the classpath when the application starts. This is done in two steps.

> [!NOTE]
> The `-prepare...` options are available from JCOReflector 2.0.1.0. They are described in the [JCOReflector documentation](https://jcoreflector.masesgroup.com/articles/usage.html).

### Step 1: prepare the runtime

Run it once, with the JCOReflector jar of the project only:

```bash
java -cp "$(clojure -Spath | tr ':' '\n' | grep -m1 jcoreflector_)" org.mases.jcobridge.netreflection.JCOReflector -preparedefaultrt
```

```powershell
$jar = ((clj -Spath) -split ';' | Where-Object { $_ -match 'jcoreflector_' } | Select-Object -First 1)
java -cp $jar org.mases.jcobridge.netreflection.JCOReflector -preparedefaultrt
```

The command extracts the runtime into the `runtime` folder of the working directory, prints the absolute path of the folder (and nothing else) and exits. The exit code is 0 only if the runtime is ready. The preparation can be repeated: if the folder already contains the runtime of the same JCOReflector artifact nothing is written.

### Step 2: run the application

Add `runtime/JCOBridge.jar` to the classpath, for example with an alias of the `deps.edn` of the application, used only after step 1:

```clojure
{:aliases {:runtime {:extra-paths ["runtime/JCOBridge.jar"]}}}
```

and start the application with `-preparedefaultrtandrun`, which `init` hands to JCOReflector: it checks that the runtime of the `runtime` folder is ready and goes on with the initialization.

```bash
clojure -M:runtime -m my.main -preparedefaultrtandrun
```

Any other way to put `runtime/JCOBridge.jar` in the classpath works as well, for example `clojure -Scp "$(clojure -Spath):runtime/JCOBridge.jar" -M -m my.main -preparedefaultrtandrun`.

> [!NOTE]
> Add `runtime/` and `JCOReflector.log` to the files ignored by the version control: the second one is the log file that JCOReflector creates in the working directory.

## Using the .NET classes

The classes reflected by JCOReflector have the name of the .NET type, in packages named after the .NET namespace in lower case: `System.Console` is `system.Console`, and `System.Collections.Generic.List<T>` is `system.collections.generic.List_1` (a suffix with the number of type parameters distinguishes the generic types). The members keep the .NET names:

```clojure
(import '[system Guid])

(let [g (Guid. "{4E601116-3051-49CA-BA2B-5C47DF33B4C2}")]
  (.Equals g g))
```

The classes available depend on the framework of the artifact. The [JCOReflector Javadoc](https://jcoreflector.masesgroup.com/net10.0/index.html) of each flavor (`net462`, `net10.0`, `net11.0` in the address) lists them.

Clojure sees only the erased signatures of the generated generic classes, so the calls of some methods need a type hint, and the instances of the generic classes cannot be created with a plain constructor: see [Generics support](generics.md).

## Version of JCOReflector

NetClj pins the version of JCOReflector it was built and tested with. A project can use another one by declaring it in its own `deps.edn`: the declaration of the project wins over the transitive one.
