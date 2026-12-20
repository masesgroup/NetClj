---
title: NetClj (use .NET from Clojure™)
_description: Main page of NetClj, which makes the .NET types reflected by JCOReflector easy to use from Clojure™ on the JVM™.
---

# NetClj

NetClj brings [JCOReflector](https://jcoreflector.masesgroup.com/) into the Clojure™ world in a simpler way: the .NET types can be used from Clojure™ code running on the JVM™, with a single dependency for each .NET flavor.

The `netclj.NetClj` namespace initializes the runtime, and `netclj.GenericSupport` creates the instances of the generic classes.

- [Introduction](articles/intro.md)
- [Using NetClj](articles/usage.md)
- [Generics support (experimental)](articles/generics.md)
- [Professional support](articles/support.md)

## Artifacts

One artifact per supported .NET runtime, like JCOReflector. Each one brings the matching `jcoreflector_*` artifact as a transitive dependency.

| Target | Artifact | Maven Central | Clojars |
|:--|:--|:--:|:--:|
| **.NET Framework 4.6.2+** | `com.masesgroup/netclj_net462` | [![Maven Central](https://img.shields.io/maven-central/v/com.masesgroup/netclj_net462.svg?label=Maven%20Central)](https://central.sonatype.com/artifact/com.masesgroup/netclj_net462) | [![Clojars](https://img.shields.io/clojars/v/com.masesgroup/netclj_net462.svg?label=Clojars)](https://clojars.org/com.masesgroup/netclj_net462) |
| **.NET 10** | `com.masesgroup/netclj_net10.0` | [![Maven Central](https://img.shields.io/maven-central/v/com.masesgroup/netclj_net10.0.svg?label=Maven%20Central)](https://central.sonatype.com/artifact/com.masesgroup/netclj_net10.0) | [![Clojars](https://img.shields.io/clojars/v/com.masesgroup/netclj_net10.0.svg?label=Clojars)](https://clojars.org/com.masesgroup/netclj_net10.0) |
| **.NET 11** | `com.masesgroup/netclj_net11.0` | [![Maven Central](https://img.shields.io/maven-central/v/com.masesgroup/netclj_net11.0.svg?label=Maven%20Central)](https://central.sonatype.com/artifact/com.masesgroup/netclj_net11.0) | [![Clojars](https://img.shields.io/clojars/v/com.masesgroup/netclj_net11.0.svg?label=Clojars)](https://clojars.org/com.masesgroup/netclj_net11.0) |

> [!NOTE]
> The snapshots of the artifacts are active: the latest changes can be used before the next release by selecting the `SNAPSHOT` version of the artifact. See [Using NetClj](articles/usage.md#using-the-latest-changes-snapshots).

> [!NOTE]
> This project follows the target framework support of JCOBridge, which in turn follows the Microsoft .NET support lifecycle. Public releases do not take on the maintenance of runtimes that Microsoft no longer supports: when Microsoft ends support for a .NET version, that target is moved to the deprecated artifacts starting with the next JCOBridge release.
> Need a build for a legacy or out-of-support target, or expert help with .NET and JVM™ integration? See [Professional Support Options](articles/support.md).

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
|Community Edition|[Conditions](https://www.jcobridge.com/pricing-26/)|
|Commercial Edition|[Information](https://www.jcobridge.com/pricing-26/)|

Latest release: [![JCOBridge nuget](https://img.shields.io/nuget/v/MASES.JCOBridge)](https://www.nuget.org/packages/MASES.JCOBridge)

## Trademarks & Legal Notice

NetClj is an independent open-source project and is not affiliated with, sponsored by, or endorsed by Cognitect, Inc., Nubank, or Microsoft Corporation.

Clojure is a registered trademark of Cognitect, Inc. .NET is a registered trademark of Microsoft Corporation. All other trademarks are the property of their respective owners.
