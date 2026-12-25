---
title: Generics support
_description: How to use the generic .NET types reflected by JCOReflector from Clojure, with the netclj.GenericSupport helper, and what to expect from them.
---

# Generics support

> [!NOTE]
> Support for .NET generic types and members is an experimental feature of [JCOReflector](https://jcoreflector.masesgroup.com/articles/generics.html): the published artifacts are generated with it enabled, and this article describes how to use the generated classes from Clojure. The details of the generation, the exclusions and the known gaps are in the JCOReflector article.

## Why Clojure needs a helper

A reflected generic .NET type (for example `List<T>`) becomes a parameterized Java class (`List_1<T extends IJCOBridgeReflected>`). .NET generics are *reified*, while Java generics are *erased*: to know which closed type it must allocate on the .NET side, JCOReflector reads the type arguments from the generic `Signature` attribute of the superclass of the instance. In Java the instance is created as an anonymous subclass, `new List_1<Foo>(){}` (note the trailing `{}`): the JVM keeps the generic information on the supertype of an anonymous subclass, even though it discards it everywhere else.

That idiom cannot be written in Clojure. `proxy`, `reify` and `gen-class` generate classes, but none of them writes the generic `Signature` attribute of the superclass. A subclass produced by those forms looks, to the reflection code, like a raw `List_1`: the type argument is lost and instantiating a generic class fails, as it does in Java when the trailing `{}` is omitted.

NetClj fills that gap with the namespace `netclj.GenericSupport`, which generates at runtime the same kind of class `javac` emits for an anonymous generic subclass.

## The `new-generic` function

```clojure
(require '[netclj.GenericSupport :as gs])

(gs/new-generic super type-args)
(gs/new-generic super type-args impls)
```

- `super` is the generated generic class to instantiate, for example `List_1` or `Comparison_1`.
- `type-args` is a vector of classes, one for each type parameter, for example `[system.Object]`. Each one must satisfy the `IJCOBridgeReflected` bound: see [What to expect from the generic classes](#what-to-expect-from-the-generic-classes).
- `impls` is an optional map from a method name to the Clojure function that implements it, for example `{"Invoke" (fn [x y] 0)}`. It is meant for the classes whose virtual methods must be overridden from Clojure; for the delegates, which have the single method `Invoke`, use [`delegate`](#the-delegate-function). The function receives the boxed arguments of the method.

The return value is an instance of a public subclass of `super`, with a no-argument constructor and the `Signature` attribute `Super<TypeArg1, ...>`.

## The `new-generic-with` function

```clojure
(gs/new-generic-with super type-args ctor-types ctor-args)
```

`new-generic` calls the no-argument constructor of `super`. `new-generic-with` is for the constructors that take arguments, such as the one of a collection that is created from another one, or the one of a dictionary that takes a comparer.

- `ctor-types` are the classes of the parameters of the constructor, as its erased signature declares them: the interfaces and the classes, not the type variables. For `List<T>(IEnumerable<T>)` it is `IEnumerable_1`.
- `ctor-args` are the values for those parameters.
- Only reference types are supported. An `IllegalArgumentException` is thrown for a primitive type, for a constructor that does not exist, or if the number of the arguments is not the one of the types.
- The generated class is cached for each class, type arguments and constructor types: a constructor with arguments does not reuse the class of the one without.

```clojure
(let [source (gs/new-list system.Object [(system.Object.) (system.Object.)])
      enumerable (gs/invoke-static IEnumerable_1 "ToIEnumerable_1" source)
      ^List_1 copy (gs/new-generic-with List_1 [system.Object] [IEnumerable_1] [enumerable])]
  (.getCount copy))                              ; => 2
```

The collections do not implement `IEnumerable_1` directly: the static `ToIEnumerable_1` of the interface returns the interface of the same .NET object. The other interfaces follow the same convention (`IList_1.ToIList_1`, ...).

## The `delegate` function

```clojure
(gs/delegate super type-args f)
```

A generic delegate (`Comparison_1`, `Action_1`, `Predicate_1`, `Func_N`, ...) has the single method `Invoke`, so the `impls` map is not needed: `delegate` is `new-generic` with `{"Invoke" f}`.

- `super` and `type-args` are the same as in `new-generic`.
- `f` is the Clojure function that implements `Invoke`. It receives the boxed arguments and its result is converted to the return type of `Invoke`: `void` discards it, `boolean` and `char` are unboxed, the other primitives go through `java.lang.Number`, and reference types are cast.
- The generated class is the one of `new-generic`, so delegates of the same class and type arguments share it.
- An `IllegalArgumentException` is thrown if `f` is not a function, or if `super` has no overridable `Invoke` method.

## The interfaces implemented from Clojure

```clojure
(gs/comparer type-arg f)
(gs/equality-comparer type-arg equals-fn hash-fn)
(gs/disposable f)
```

For some .NET interfaces JCOReflector generates a `<Interface>Listener` class (`IComparer_1Listener`, `IEqualityComparer_1Listener`, `IDisposableListener`): an abstract class that implements the interface and forwards to Java the calls that come from .NET. The three functions create the instance of the listener from Clojure functions, with the generated class that `new-generic` builds.

- **`comparer`** creates an `IComparer<T>`: `f` receives the two values and returns a number, negative, zero or positive.
- **`equality-comparer`** creates an `IEqualityComparer<T>`: `equals-fn` receives two values and returns a boolean, `hash-fn` receives one value and returns an int. The result is passed to the constructors that take it, with [`new-generic-with`](#the-new-generic-with-function).
- **`disposable`** creates an `IDisposable` whose `Dispose` calls `f`, with no arguments. The interface for .NET is the `getJCOInstance` of the result.
- `type-arg` is the reflected class of `T`, and the values that the functions receive are instances of that class: for example `system.Int32` with `getValue`, or `NetString`.
- The listeners are `AutoCloseable`: `with-open` closes them at the end of the use. Do not close one while .NET still uses it, as the comparer of a dictionary.
- Only the interfaces that have a listener can be implemented: today `IComparer<T>`, `IEqualityComparer<T>` and `IDisposable`.
- An `IllegalArgumentException` is thrown if an implementation is not a function, or if the class of the listener is not in the classpath.

```clojure
;; a list sorted in descending order through Sort(IComparer_1)
(with-open [descending (gs/comparer system.Int32
                                    (fn [x y] (compare (.getValue ^Int32 y) (.getValue ^Int32 x))))]
  (gs/invoke lst "Sort" descending))

;; a dictionary whose keys are compared ignoring the case
(let [ignore-case (gs/equality-comparer
                   NetString
                   (fn [x y] (.equalsIgnoreCase (.getValue ^NetString x) (.getValue ^NetString y)))
                   (fn [v] (.hashCode (.toLowerCase (.getValue ^NetString v) java.util.Locale/ROOT))))
      dict (gs/new-generic-with Dictionary_2 [NetString Int32] [IEqualityComparer_1] [ignore-case])]
  (gs/invoke dict "Add" (NetString/valueOf "abc") (Int32/valueOf 1))
  (gs/invoke dict "ContainsKey" (NetString/valueOf "ABC")))   ; => true
```

## The collection constructors

```clojure
(gs/new-list elem-class)                  (gs/new-list elem-class elems)
(gs/new-hash-set elem-class)              (gs/new-hash-set elem-class elems)
(gs/new-dictionary key-class value-class) (gs/new-dictionary key-class value-class entries)
```

They create a `List<T>`, a `HashSet<T>` and a `Dictionary<TKey, TValue>`, optionally with the initial content.

- The type arguments are reflected classes, like in `new-generic`: for example `system.Object` or `system.UInt32`.
- `elems` is any sequence of instances of reflected classes. `entries` is a map or a sequence of `[key value]` pairs, with keys and values that are instances of reflected classes. An element of another kind, such as a Clojure number, is rejected with an `IllegalArgumentException`.
- The elements are added with [`invoke`](#the-invoke-and-invoke-static-functions), which selects the generic `Add(T)` or `Add(K, V)` and never the explicit-interface overload that Clojure would bind.
- The result is an instance of `List_1`, `HashSet_1` or `Dictionary_2`: hint it as such to call its methods.
- The classes are looked up by name when the function is called: the artifact of the runtime must be in the classpath, otherwise an `IllegalArgumentException` says which class is missing.

## The `invoke` and `invoke-static` functions

```clojure
(gs/invoke obj method-name & args)
(gs/invoke-static cls method-name & args)
```

Clojure sees only the erased signatures of the generated generic classes, so a call written with the plain interop can be bound to an overload that `javac` would not select. `invoke` calls an instance method with the overload that `javac` would select, and `invoke-static` does the same for a static method of the class `cls`:

```clojure
(gs/invoke lst "Add" (system.Object.))   ; no type hint on the argument
(gs/invoke lst "Sort" comparison)        ; no reflection by hand
(gs/invoke lst "Insert" 0 x)             ; a Clojure number for an int parameter
(gs/invoke-static UInt32 "Parse" "7")
```

The method is selected in three steps:

1. Among the public methods with that name, the ones with the same number of parameters and with classes compatible with the arguments. `nil` matches any reference type, and a Clojure number is accepted, and converted, for the primitive parameters.
2. The methods declared with the type variables of the class, such as `Add(T)` or `Add(K, V)`, win over the others. The explicit-interface overloads, which Clojure finds more specific because of the erasure and which throw `UnsupportedOperationException`, are never chosen.
3. Among the remaining ones, the most specific.

The other rules:

- An `IllegalArgumentException` that lists the candidates is thrown if no method is applicable, or if several are and none is more specific.
- The selected method is cached for each class, method name and classes of the arguments, so the same call shape does not search it again.
- The value returned is the one of the method, `nil` for `void`. The exceptions of the .NET side are rethrown as they are.

## Examples

```clojure
(ns example
  (:require [netclj.GenericSupport :as gs])
  (:import [system Comparison_1]
           [system.collections.generic Dictionary_2 List_1]))

;; a List<System.Object>
(let [lst (gs/new-generic List_1 [system.Object])]
  ;; invoke selects the right Add: see "The invoke and invoke-static functions"
  (gs/invoke lst "Add" (system.Object.))
  (.getCount ^List_1 lst))                      ; => 1

;; a Dictionary<System.Object, System.Object>: one type argument for each type parameter
(let [dict (gs/new-generic Dictionary_2 [system.Object system.Object])]
  (gs/invoke dict "Add" (system.Object.) (system.Object.))
  (.getCount ^Dictionary_2 dict))               ; => 1

;; the same collections with the constructors: the initial elements are added with the right Add
(let [^List_1 lst (gs/new-list system.Object [(system.Object.)])
      ^Dictionary_2 dict (gs/new-dictionary system.Object system.Object
                                            [[(system.Object.) (system.Object.)]])]
  [(.getCount lst) (.getCount dict)])           ; => [1 1]

;; a Comparison<System.Object> delegate implemented by a Clojure function
(def comparison
  (gs/delegate Comparison_1 [system.Object] (fn [x y] 0)))
```

A generic delegate is created with `delegate`, which is a shortcut of `new-generic` with the `Invoke` method as the only entry of `impls`. The delegate can be passed to the .NET methods that take it, for example `List<T>.Sort`, through `invoke`, which selects `Sort(Comparison_1)` where Clojure would bind the plain call to `Sort(IComparer_1)`:

```clojure
(gs/invoke lst "Sort" comparison)
```

The tests in `tests/jvm/generics` are complete, runnable examples of these idioms.

## How it works

The helper builds the bytecode of the subclass with the ASM copy that ships inside Clojure (`clojure.asm`), so it needs no extra dependency:

- The class has a public no-argument constructor that calls the one of the superclass, and a public field `impl` that holds a Clojure function.
- For every method named in `impls`, the helper looks for the overridable method in the hierarchy of the superclass (public or protected, not static, not final; bridge and synthetic methods are skipped) and overrides it. The override boxes the arguments, calls `impl` with the name of the method and the array of the arguments, and converts the result back to the declared return type: `void` discards it, `boolean` and `char` are unboxed, the other primitives go through `java.lang.Number`, and reference types are cast. A `Comparison<T>` delegate receives therefore two objects and must return a number, converted to `int`.
- The generated classes are cached for each combination of superclass, type arguments and overridden method names, so repeated calls with the same shape reuse a single class.
- The generated class is defined **in the same package and class loader as the superclass**, and is named `<package of the superclass>.DynamicGeneratedN` (for example `system.collections.generic.DynamicGenerated1`). This is required: when an instance crosses the bridge, JCOBridge resolves the class by name to read its generic signature and to decide which .NET type to allocate. On Java 9 and later the class is defined with `MethodHandles.Lookup.defineClass`; a reflective fallback on `ClassLoader.defineClass` exists for Java 8.

## What to expect from the generic classes

The rules are those of the classes generated by JCOReflector, and they are the same for every language. The ones that matter most when writing Clojure:

- **Naming.** A generic type has the suffix `_<number of type parameters>` (`List_1`, `Dictionary_2`), to distinguish types with the same name and a different number of parameters.
- **Type arguments are reflected classes.** Every type parameter is bounded by `IJCOBridgeReflected`, the marker interface of the generated classes, and this is what allows the type argument to cross the bridge. A plain Java type, such as `java.lang.String`, or a Java primitive cannot be a type argument: `System.String` and the native-mapped .NET primitives are mapped onto them. A value type that has no Java equivalent, such as `UInt32`, is a generated class and can be a type argument; the wrappers of the other primitives are `system.Boolean`, `system.Byte`, `system.Double`, `system.Float`, `system.Int16`, `system.Int32` and `system.Int64`.
- **Raw types.** When a .NET type fixes a type argument that the bound does not allow (for example `KeyedCollection<string, TItem>`), the reference is generated without type arguments: the class is usable, but loses the type information on that reference.
- **Exceptions are not generic.** A .NET generic exception is generated as a plain class, and the member that would return the type parameter returns `IJCOBridgeReflected`.
- **`ref` and `out` parameters** are passed through `JCORefOut`, with an existing instance supplied by the caller. The result of the call comes back through that instance.
- **What is not reflected.** The `ref struct` types (`Span<T>`, ...), the "generic math" interfaces of `System.Numerics`, the members with a method-level type parameter, the static members that use a type parameter of the class, and the members that would collide after the erasure are not reflected, because Java has no way to represent them.
- **Constraints.** The `where` constraints of a .NET generic are not reflected: they are enforced by the CLR when the closed type is built, so a violation is reported at runtime.

The members of a class mirror the framework the artifact was generated from: a member that does not exist on .NET Framework, such as `Dictionary<TKey,TValue>.TryAdd`, is not offered by the `net462` artifact.

## Limits of the helper

- **Constructors with arguments take reference types.** `new-generic` calls the constructor without arguments; [`new-generic-with`](#the-new-generic-with-function) reaches the ones with arguments, but only if their parameters are reference types: a primitive parameter, such as the capacity of `Dictionary<TKey,TValue>`, is not supported.
- **Plain type arguments only.** The generated `Signature` lists every type argument as a simple class, so a parameterized type argument (`List<List<Foo>>`) cannot be expressed. JCOReflector agrees: it throws an `IllegalArgumentException` ("unsupported generic argument") for anything that is not a plain class.
- **Overrides are selected by name.** If several overridable methods have the same name, the helper picks the first non-bridge one it finds in the hierarchy: one entry of `impls` cannot target a specific overload.
- **Overload resolution with the plain interop.** A call written with the plain interop, such as `(.Add lst x)`, can be bound by Clojure to a more specific overload than the one `javac` selects through the generic parameter (`Add(T)`): an explicit-interface `Add(...)`, which throws `UnsupportedOperationException`. Use [`invoke`](#the-invoke-and-invoke-static-functions), or hint the argument as `IJCOBridgeReflected` on a local (a hint on the constructor call itself, as in `^IJCOBridgeReflected (system.Object.)`, is ignored by the compiler).
- **`invoke` and equally specific overloads.** The method is selected by the classes of the arguments at runtime. If several overloads are applicable and none is more specific, for example `nil` for `Sort(Comparison_1)` or `Sort(IComparer_1)`, the call is an error that lists them: pass an instance of the intended class.
- **Instances only.** The helper does not make reachable the static members or the method-level type parameters that JCOReflector does not reflect.
- **It may change.** The helper is new and the generics support of JCOReflector is experimental.
