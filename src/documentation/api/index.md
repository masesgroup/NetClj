---
title: APIs of NetClj
_description: API reference of the Clojure namespaces of NetClj.
---

# NetClj API

# Table of contents
-  [`netclj.GenericSupport`](#netclj.genericsupport)  - Clojure cannot declare <code>new List_1&lt;T&gt;() {}</code>: proxy and gen-class do not write the generic Signature attribute of the superclass, which is what JCOReflector reads to learn the type arguments.
    -  [`new-generic`](#netclj.genericsupport/new-generic) - Creates an instance of an anonymous-like subclass of super parameterized with type-args (a vector of classes).
-  [`netclj.NetClj`](#netclj.netclj)  - Entry point of NetClj: initialization of JCOReflector, and so of JCOBridge.
    -  [`init`](#netclj.netclj/init) - Forwards the command line arguments to JCOReflector/init, which hands them to JCOBridge.

-----
# <a name="netclj.genericsupport">netclj.GenericSupport</a>


Clojure cannot declare `new List_1<T>() {}`: proxy and gen-class do not write the generic
  Signature attribute of the superclass, which is what JCOReflector reads to learn the type
  arguments. This namespace generates, at runtime, the same kind of class javac produces for
  an anonymous generic subclass: a public no-arg subclass whose Signature is
  Super<TypeArg1, ...>. Methods named in `impls` are overridden and forwarded to Clojure fns.

  Entry point: [`new-generic`](#netclj.genericsupport/new-generic). The namespace does not depend on any JCOReflector runtime
  (net462, net10.0, net11.0): it only needs the JVM and the ASM bundled with Clojure.




## <a name="netclj.genericsupport/new-generic">`new-generic`</a>
``` clojure
(new-generic super type-args)
(new-generic super type-args impls)
```
Function.

Creates an instance of an anonymous-like subclass of super parameterized with type-args
  (a vector of classes). impls maps a method name to the fn that implements it, e.g.
  {"Invoke" (fn [x y] 0)}; the fn receives the (boxed) arguments of the method.
<p><sub><a href="https://github.com/masesgroup/NetClj/blob/a7ee58a32fa9f41fe620b28b5fa05d7ca6e096f6abf98d8a7bd8043e5de377fc/src/jvm/clojure/netclj/GenericSupport.clj#L182-L192">Source</a></sub></p>

-----
# <a name="netclj.netclj">netclj.NetClj</a>


Entry point of NetClj: initialization of JCOReflector, and so of JCOBridge.

  [`init`](#netclj.netclj/init) is called by the main function of the application before the first use of a reflected
  class. The runtime must have been prepared (JCOReflector -preparedefaultrt) and JCOBridge.jar must
  be in the classpath (see the documentation); the options of JCOReflector, such as
  -preparedefaultrtandrun, are part of the arguments and are interpreted by JCOReflector. The namespace works with every JCOReflector runtime (net462, net10.0, net11.0):
  the JCOReflector class has the same name in all of them.




## <a name="netclj.netclj/init">`init`</a>
``` clojure
(init)
(init args)
```
Function.

Forwards the command line arguments to JCOReflector/init, which hands them to JCOBridge.
  `args` is a sequence of strings (the `& args` of -main, possibly nil).
<p><sub><a href="https://github.com/masesgroup/NetClj/blob/a7ee58a32fa9f41fe620b28b5fa05d7ca6e096f6abf98d8a7bd8043e5de377fc/src/jvm/clojure/netclj/NetClj.clj#L33-L39">Source</a></sub></p>
