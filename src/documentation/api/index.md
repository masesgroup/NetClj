---
title: APIs of NetClj
_description: API reference of the Clojure namespaces of NetClj.
---

# NetClj API

# Table of contents
-  [`netclj.GenericSupport`](#netclj.genericsupport)  - Clojure cannot declare <code>new List_1&lt;T&gt;() {}</code>: proxy and gen-class do not write the generic Signature attribute of the superclass, which is what JCOReflector reads to learn the type arguments.
    -  [`->clj`](#netclj.genericsupport/->clj) - The Clojure value of x if it is the wrapper of a native type, otherwise x itself.
    -  [`->net`](#netclj.genericsupport/->net) - The reflected wrapper of the native value x for the native type t (:int, :string, ...
    -  [`as-enumerable`](#netclj.genericsupport/as-enumerable) - The System.Collections.Generic.IEnumerable<T> interface of the .NET collection coll, as the methods of System.Linq.Enumerable take it: the collections extend NetObjectEnumerable and do not implement IEnumerable_1.
    -  [`comparer`](#netclj.genericsupport/comparer) - Creates a System.Collections.Generic.IComparer<T> implemented by the Clojure fn f, where T is type-arg (a reflected class, for example system.Int32, or a native type: :int).
    -  [`delegate`](#netclj.genericsupport/delegate) - Creates an instance of the generic delegate class <code>super</code> parameterized with <code>type-args</code> (a vector of classes), whose method Invoke calls the Clojure fn <code>f</code>: (delegate Comparison_1 [system.Object] (fn [a b] 0)) It is [<code>new-generic</code>](#netclj.genericsupport/new-generic) with {"Invoke" f}: same cache, the fn receives the (boxed) arguments and its result is converted to the return type of Invoke (void, boolean, numbers and objects).
    -  [`disposable`](#netclj.genericsupport/disposable) - Creates a System.IDisposable whose Dispose calls the Clojure fn f, with no arguments.
    -  [`enumerable`](#netclj.genericsupport/enumerable) - A System.Collections.Generic.IEnumerable<T> over the Java or Clojure collection coll (an Iterable), where T is type-arg: a reflected class, or a native type (:int, :string, ...), and then the items of coll are native values.
    -  [`equality-comparer`](#netclj.genericsupport/equality-comparer) - Creates a System.Collections.Generic.IEqualityComparer<T> implemented by the Clojure fns equals-fn (two values, returns a boolean) and hash-fn (one value, returns an int), where T is type-arg.
    -  [`invoke`](#netclj.genericsupport/invoke) - Calls the instance method method-name of obj with the overload that javac would select, which Clojure cannot find because it sees only the erased signatures: (invoke lst "Add" (system.Object.)) ; no type hint on the argument (invoke lst "Sort" comparison) ; no reflection by hand (invoke lst "Insert" 0 x) ; a Clojure number for an int parameter (invoke ints "Add" 5) ; the list of :int takes a native value for the type variable When the class has native types as type arguments (a list of :int), a native value is accepted for the parameters declared with the type variable, and converted to the wrapper.
    -  [`invoke-static`](#netclj.genericsupport/invoke-static) - Like invoke, for a static method of the class cls: (invoke-static UInt32 "Parse" "7").
    -  [`new-dictionary`](#netclj.genericsupport/new-dictionary) - Creates a System.Collections.Generic.Dictionary<TKey, TValue>, where TKey is key-class and TValue is value-class, optionally with the initial entries: a map or a sequence of [key value] pairs, whose keys and values must be instances of reflected classes: (new-dictionary system.Object system.Object [[k1 v1] [k2 v2]]) The result is a Dictionary_2.
    -  [`new-generic`](#netclj.genericsupport/new-generic) - Creates an instance of an anonymous-like subclass of super parameterized with type-args (a vector of classes).
    -  [`new-generic-with`](#netclj.genericsupport/new-generic-with) - As new-generic, for a constructor of super that takes arguments: ctor-types are the classes of its parameters, as the erased signature declares them (interfaces and classes, not the type variables), and ctor-args the values: (new-generic-with List_1 [system.Object] [IEnumerable_1] [enumerable]) Only reference types are supported.
    -  [`new-hash-set`](#netclj.genericsupport/new-hash-set) - Creates a System.Collections.Generic.HashSet<T>, where T is elem-class, optionally with the initial elements elems: (new-hash-set system.Object [a b]).
    -  [`new-list`](#netclj.genericsupport/new-list) - Creates a System.Collections.Generic.List<T>, where T is elem-class (a reflected class, for example system.Object or system.UInt32, or a native type: :int, :string, ...), optionally with the initial elements of the collection elems, whose items must be instances of reflected classes, or native values if T is a native type: (new-list system.Object) (new-list system.UInt32 [(UInt32/Parse "1") (UInt32/Parse "2")]) (new-list :int [1 2 3]) The result is a List_1: hint it as such to call its methods.
-  [`netclj.NetClj`](#netclj.netclj)  - Entry point of NetClj: initialization of JCOReflector, and so of JCOBridge.
    -  [`init`](#netclj.netclj/init) - Forwards the command line arguments to JCOReflector/init, which hands them to JCOBridge.

-----
# <a name="netclj.genericsupport">netclj.GenericSupport</a>


Clojure cannot declare `new List_1<T>() {}`: proxy and gen-class do not write the generic
  Signature attribute of the superclass, which is what JCOReflector reads to learn the type
  arguments. This namespace generates, at runtime, the same kind of class javac produces for
  an anonymous generic subclass: a public no-arg subclass whose Signature is
  Super<TypeArg1, ...>. Methods named in `impls` are overridden and forwarded to Clojure fns.

  Entry points: [`new-generic`](#netclj.genericsupport/new-generic) and [`new-generic-with`](#netclj.genericsupport/new-generic-with) (for the constructors that take arguments), [`comparer`](#netclj.genericsupport/comparer),
  [`equality-comparer`](#netclj.genericsupport/equality-comparer) and [`disposable`](#netclj.genericsupport/disposable) for the interfaces implemented from Clojure, [`delegate`](#netclj.genericsupport/delegate) for the generic delegates,
  [`->net`](#netclj.genericsupport/->net) and [`->clj`](#netclj.genericsupport/->clj) for the native types (the type arguments can be given as `:int`, `:string`, ...),
  [`as-enumerable`](#netclj.genericsupport/as-enumerable) and [`enumerable`](#netclj.genericsupport/enumerable) for the IEnumerable<T> of a .NET collection and of a Java one, [`new-list`](#netclj.genericsupport/new-list), [`new-dictionary`](#netclj.genericsupport/new-dictionary)
  and [`new-hash-set`](#netclj.genericsupport/new-hash-set) for the common collections, and [`invoke`](#netclj.genericsupport/invoke) and [`invoke-static`](#netclj.genericsupport/invoke-static) to call the methods
  of the generic instances with the overload that javac would select. The namespace does not depend on any JCOReflector
  runtime (net462, net10.0, net11.0): it only needs the JVM and the ASM bundled with Clojure, and the
  collection classes are looked up by name when the constructors are called.




## <a name="netclj.genericsupport/->clj">`->clj`</a>
``` clojure
(->clj x)
```
Function.

The Clojure value of x if it is the wrapper of a native type, otherwise x itself. System.Byte, which is
  unsigned, gives a number from 0 to 255; System.Single gives a double.
<p><sub><a href="https://github.com/masesgroup/NetClj/blob/aa7df1a123f6308a449d4ea9261ead68a3cf41701cbe07bef88ab23cb334fdf3/src/jvm/clojure/netclj/GenericSupport.clj#L361-L371">Source</a></sub></p>

## <a name="netclj.genericsupport/->net">`->net`</a>
``` clojure
(->net t x)
```
Function.

The reflected wrapper of the native value x for the native type t (:int, :string, ... or the Java
  class): (->net :int 42). A value that is already reflected is returned as it is. An
  IllegalArgumentException if t is not a native type, or x is not a value of it.
<p><sub><a href="https://github.com/masesgroup/NetClj/blob/aa7df1a123f6308a449d4ea9261ead68a3cf41701cbe07bef88ab23cb334fdf3/src/jvm/clojure/netclj/GenericSupport.clj#L350-L359">Source</a></sub></p>

## <a name="netclj.genericsupport/as-enumerable">`as-enumerable`</a>
``` clojure
(as-enumerable coll)
```
Function.

The System.Collections.Generic.IEnumerable<T> interface of the .NET collection coll, as the methods of
  System.Linq.Enumerable take it: the collections extend NetObjectEnumerable and do not implement
  IEnumerable_1. It wraps the JCO instance of coll in an IEnumerable_1Implementation.

    (invoke-static Enumerable "Where" (as-enumerable lst) predicate)

  The result is an Iterable, as the collections; its asIterable gives a typed iteration.
<p><sub><a href="https://github.com/masesgroup/NetClj/blob/aa7df1a123f6308a449d4ea9261ead68a3cf41701cbe07bef88ab23cb334fdf3/src/jvm/clojure/netclj/GenericSupport.clj#L656-L674">Source</a></sub></p>

## <a name="netclj.genericsupport/comparer">`comparer`</a>
``` clojure
(comparer type-arg f)
```
Function.

Creates a System.Collections.Generic.IComparer<T> implemented by the Clojure fn f, where T is type-arg
  (a reflected class, for example system.Int32, or a native type: :int). f receives the two values, as
  instances of the reflected class, or as native values if the type is a native one, and returns a number:
  negative, zero or positive.

    (comparer system.Int32 (fn [x y] (compare (.getValue ^Int32 y) (.getValue ^Int32 x))))

  The result is an IComparer_1 to pass to the .NET methods that take it (Sort), and is AutoCloseable:
  with-open closes it at the end of the use. Do not close it while .NET still uses it.
<p><sub><a href="https://github.com/masesgroup/NetClj/blob/aa7df1a123f6308a449d4ea9261ead68a3cf41701cbe07bef88ab23cb334fdf3/src/jvm/clojure/netclj/GenericSupport.clj#L619-L631">Source</a></sub></p>

## <a name="netclj.genericsupport/delegate">`delegate`</a>
``` clojure
(delegate super type-args f)
```
Function.

Creates an instance of the generic delegate class `super` parameterized with `type-args` (a
  vector of classes), whose method Invoke calls the Clojure fn `f`:

    (delegate Comparison_1 [system.Object] (fn [a b] 0))

  It is [`new-generic`](#netclj.genericsupport/new-generic) with {"Invoke" f}: same cache, the fn receives the (boxed) arguments and its
  result is converted to the return type of Invoke (void, boolean, numbers and objects).
  With native type arguments (`:int`, `:boolean`, ...) `f` receives native values, and returns the native
  value for the result declared with a type variable: (delegate Func_2 [:int :boolean] (fn [x] (> x 1))).
  IllegalArgumentException if `f` is not a function or `super` has no overridable Invoke method.
<p><sub><a href="https://github.com/masesgroup/NetClj/blob/aa7df1a123f6308a449d4ea9261ead68a3cf41701cbe07bef88ab23cb334fdf3/src/jvm/clojure/netclj/GenericSupport.clj#L240-L255">Source</a></sub></p>

## <a name="netclj.genericsupport/disposable">`disposable`</a>
``` clojure
(disposable f)
```
Function.

Creates a System.IDisposable whose Dispose calls the Clojure fn f, with no arguments. The result is
  an IDisposableListener, AutoCloseable as comparer; the interface for .NET is its getJCOInstance.
<p><sub><a href="https://github.com/masesgroup/NetClj/blob/aa7df1a123f6308a449d4ea9261ead68a3cf41701cbe07bef88ab23cb334fdf3/src/jvm/clojure/netclj/GenericSupport.clj#L649-L654">Source</a></sub></p>

## <a name="netclj.genericsupport/enumerable">`enumerable`</a>
``` clojure
(enumerable type-arg coll)
```
Function.

A System.Collections.Generic.IEnumerable<T> over the Java or Clojure collection coll (an Iterable), where
  T is type-arg: a reflected class, or a native type (:int, :string, ...), and then the items of coll are
  native values.

    (invoke lst "AddRange" (enumerable :int [1 2 3]))

  .NET enumerates coll when the result is used, and can do it more than once. An exception thrown by coll
  reaches the .NET code that enumerates, and so its caller.
<p><sub><a href="https://github.com/masesgroup/NetClj/blob/aa7df1a123f6308a449d4ea9261ead68a3cf41701cbe07bef88ab23cb334fdf3/src/jvm/clojure/netclj/GenericSupport.clj#L676-L689">Source</a></sub></p>

## <a name="netclj.genericsupport/equality-comparer">`equality-comparer`</a>
``` clojure
(equality-comparer type-arg equals-fn hash-fn)
```
Function.

Creates a System.Collections.Generic.IEqualityComparer<T> implemented by the Clojure fns equals-fn
  (two values, returns a boolean) and hash-fn (one value, returns an int), where T is type-arg. The values
  are instances of the reflected class, or native values if type-arg is a native type (:string). It is the IEqualityComparer_1 to pass to the constructors that
  take it: see new-generic-with.

    (new-generic-with Dictionary_2 [NetString Int32] [IEqualityComparer_1]
                      [(equality-comparer NetString eq-fn hash-fn)])

  It is AutoCloseable, as comparer.
<p><sub><a href="https://github.com/masesgroup/NetClj/blob/aa7df1a123f6308a449d4ea9261ead68a3cf41701cbe07bef88ab23cb334fdf3/src/jvm/clojure/netclj/GenericSupport.clj#L633-L647">Source</a></sub></p>

## <a name="netclj.genericsupport/invoke">`invoke`</a>
``` clojure
(invoke obj method-name & args)
```
Function.

Calls the instance method method-name of obj with the overload that javac would select, which
  Clojure cannot find because it sees only the erased signatures:

    (invoke lst "Add" (system.Object.))   ; no type hint on the argument
    (invoke lst "Sort" comparison)        ; no reflection by hand
    (invoke lst "Insert" 0 x)             ; a Clojure number for an int parameter
    (invoke ints "Add" 5)                 ; the list of :int takes a native value for the type variable

  When the class has native types as type arguments (a list of :int), a native value is accepted for the
  parameters declared with the type variable, and converted to the wrapper. The method is selected by
  the number and by the classes of the arguments (nil matches any reference type), then cached: the same call shape does not search it again. An
  IllegalArgumentException lists the candidates if no method is applicable or if the call is
  ambiguous. The value returned is the one of the method, nil for void.
<p><sub><a href="https://github.com/masesgroup/NetClj/blob/aa7df1a123f6308a449d4ea9261ead68a3cf41701cbe07bef88ab23cb334fdf3/src/jvm/clojure/netclj/GenericSupport.clj#L540-L558">Source</a></sub></p>

## <a name="netclj.genericsupport/invoke-static">`invoke-static`</a>
``` clojure
(invoke-static cls method-name & args)
```
Function.

Like invoke, for a static method of the class cls: (invoke-static UInt32 "Parse" "7").
<p><sub><a href="https://github.com/masesgroup/NetClj/blob/aa7df1a123f6308a449d4ea9261ead68a3cf41701cbe07bef88ab23cb334fdf3/src/jvm/clojure/netclj/GenericSupport.clj#L560-L563">Source</a></sub></p>

## <a name="netclj.genericsupport/new-dictionary">`new-dictionary`</a>
``` clojure
(new-dictionary key-class value-class)
(new-dictionary key-class value-class entries)
```
Function.

Creates a System.Collections.Generic.Dictionary<TKey, TValue>, where TKey is key-class and
  TValue is value-class, optionally with the initial entries: a map or a sequence of [key value]
  pairs, whose keys and values must be instances of reflected classes:

    (new-dictionary system.Object system.Object [[k1 v1] [k2 v2]])

  The result is a Dictionary_2.
<p><sub><a href="https://github.com/masesgroup/NetClj/blob/aa7df1a123f6308a449d4ea9261ead68a3cf41701cbe07bef88ab23cb334fdf3/src/jvm/clojure/netclj/GenericSupport.clj#L599-L612">Source</a></sub></p>

## <a name="netclj.genericsupport/new-generic">`new-generic`</a>
``` clojure
(new-generic super type-args)
(new-generic super type-args impls)
```
Function.

Creates an instance of an anonymous-like subclass of super parameterized with type-args
  (a vector of classes). impls maps a method name to the fn that implements it, e.g.
  {"Invoke" (fn [x y] 0)}; the fn receives the (boxed) arguments of the method.
<p><sub><a href="https://github.com/masesgroup/NetClj/blob/aa7df1a123f6308a449d4ea9261ead68a3cf41701cbe07bef88ab23cb334fdf3/src/jvm/clojure/netclj/GenericSupport.clj#L197-L211">Source</a></sub></p>

## <a name="netclj.genericsupport/new-generic-with">`new-generic-with`</a>
``` clojure
(new-generic-with super type-args ctor-types ctor-args)
```
Function.

As new-generic, for a constructor of super that takes arguments: ctor-types are the classes of its
  parameters, as the erased signature declares them (interfaces and classes, not the type variables),
  and ctor-args the values:

    (new-generic-with List_1 [system.Object] [IEnumerable_1] [enumerable])

  Only reference types are supported. IllegalArgumentException if the constructor does not exist, or
  if the number of the arguments is not the one of the types.
<p><sub><a href="https://github.com/masesgroup/NetClj/blob/aa7df1a123f6308a449d4ea9261ead68a3cf41701cbe07bef88ab23cb334fdf3/src/jvm/clojure/netclj/GenericSupport.clj#L213-L236">Source</a></sub></p>

## <a name="netclj.genericsupport/new-hash-set">`new-hash-set`</a>
``` clojure
(new-hash-set elem-class)
(new-hash-set elem-class elems)
```
Function.

Creates a System.Collections.Generic.HashSet<T>, where T is elem-class, optionally with the
  initial elements elems: (new-hash-set system.Object [a b]). The elements follow the rules of
  new-list, and the result is a HashSet_1.
<p><sub><a href="https://github.com/masesgroup/NetClj/blob/aa7df1a123f6308a449d4ea9261ead68a3cf41701cbe07bef88ab23cb334fdf3/src/jvm/clojure/netclj/GenericSupport.clj#L588-L597">Source</a></sub></p>

## <a name="netclj.genericsupport/new-list">`new-list`</a>
``` clojure
(new-list elem-class)
(new-list elem-class elems)
```
Function.

Creates a System.Collections.Generic.List<T>, where T is elem-class (a reflected class, for
  example system.Object or system.UInt32, or a native type: :int, :string, ...), optionally with the
  initial elements of the collection elems, whose items must be instances of reflected classes, or
  native values if T is a native type:

    (new-list system.Object)
    (new-list system.UInt32 [(UInt32/Parse "1") (UInt32/Parse "2")])
    (new-list :int [1 2 3])

  The result is a List_1: hint it as such to call its methods.
<p><sub><a href="https://github.com/masesgroup/NetClj/blob/aa7df1a123f6308a449d4ea9261ead68a3cf41701cbe07bef88ab23cb334fdf3/src/jvm/clojure/netclj/GenericSupport.clj#L570-L586">Source</a></sub></p>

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
<p><sub><a href="https://github.com/masesgroup/NetClj/blob/aa7df1a123f6308a449d4ea9261ead68a3cf41701cbe07bef88ab23cb334fdf3/src/jvm/clojure/netclj/NetClj.clj#L33-L39">Source</a></sub></p>
