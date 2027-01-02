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
- `type-args` is a vector with one element for each type parameter, for example `[system.Object]`. An element is a class that satisfies the `IJCOBridgeReflected` bound (see [What to expect from the generic classes](#what-to-expect-from-the-generic-classes)), or a native type given as a keyword or as its Java class: `[:int]`, `[String]` (see [The native types](#the-native-types)).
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
- `f` is the Clojure function that implements `Invoke`. It receives the boxed arguments (native values if the type arguments are native types) and its result is converted to the return type of `Invoke`: `void` discards it, `boolean` and `char` are unboxed, the other primitives go through `java.lang.Number`, and reference types are cast.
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
- `type-arg` is the reflected class of `T`, and the values that the functions receive are instances of that class: for example `system.Int32` with `getValue`, or `NetString`. If `type-arg` is a native type (`:int`, `:string`), the functions receive native values instead: `(gs/comparer :int (fn [x y] (compare y x)))`.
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

- The type arguments are the ones of `new-generic`: reflected classes, such as `system.Object` or `system.UInt32`, or native types, such as `:int` or `:string`.
- `elems` is any sequence of instances of reflected classes, or of native values if the type argument is a native type: `(gs/new-list :int [1 2 3])`. `entries` is a map or a sequence of `[key value]` pairs, with the same rule for keys and values. An element of another kind, such as a Clojure number for a list of `system.Object`, is rejected with an `IllegalArgumentException`.
- The elements are added with [`invoke`](#the-invoke-and-invoke-static-functions), which selects the generic `Add(T)` or `Add(K, V)` and never the explicit-interface overload that Clojure would bind.
- The result is an instance of `List_1`, `HashSet_1` or `Dictionary_2`: hint it as such to call its methods.
- The classes are looked up by name when the function is called: the artifact of the runtime must be in the classpath, otherwise an `IllegalArgumentException` says which class is missing.

## The native types

```clojure
(gs/new-list :int [1 2 3])
(gs/new-dictionary :string :int {"a" 1 "b" 2})
(gs/->net :int 42)        ; the wrapper of the native value
(gs/->clj wrapper)        ; the Clojure value of a wrapper
```

The native types, such as `int` or `String`, cannot fill a type parameter, because every one is bounded by `IJCOBridgeReflected`. JCOReflector generates a reflected wrapper for each of them, and the helpers accept the native type in place of the wrapper, as a keyword or as its Java class:

| Keyword | Java class | Reflected wrapper |
|:--|:--|:--|
| `:int` | `Integer` | `system.Int32` |
| `:long` | `Long` | `system.Int64` |
| `:short` | `Short` | `system.Int16` |
| `:byte` | | `system.Byte` (unsigned, from 0 to 255) |
| `:double` | `Double` | `system.Double` |
| `:single`, `:float` | `Float` | `system.Single` |
| `:boolean` | `Boolean` | `system.Boolean` |
| `:char` | `Character` | `system.Char` |
| `:string` | `String` | `NetString` |

- Every function that takes type arguments (`new-generic`, `new-generic-with`, `delegate`, the collection constructors, the comparers) accepts them. The `Signature` of the generated class names the wrapper, which is what JCOBridge reads. The wrapper classes can still be used directly.
- With a native type argument the values are native. The initial elements of the collections are, and so are the arguments of [`invoke`](#the-invoke-and-invoke-static-functions) for the parameters declared with the type variable: `(gs/invoke lst "Add" 4)` on a list of `:int`. The conversion is based on the type arguments in the signature of the class that was created.
- `->net` converts a native value into the wrapper of the type given, and returns a value that is already reflected as it is. `->clj` converts a wrapper into the Clojure value, and any other value is returned as it is. `system.Byte`, which is unsigned, gives a number from 0 to 255, and `system.Single` gives a double.
- An `IllegalArgumentException` is thrown for an unknown keyword, for a value of another kind (a string for `:int`, or a decimal, since the integral types take integral values only) and for a value out of range (`300` for `:byte`, `5000000000` for `:int`).
- The Clojure functions that .NET calls (those of `delegate`, `comparer`, `equality-comparer` and the `impls` of `new-generic`) receive native values when the type argument is a native type, and return the native value for the result declared with the type variable: see [Native values in the callbacks](#native-values-in-the-callbacks).

```clojure
(let [lst (gs/new-list :int [1 2 3])]
  (gs/invoke lst "Add" 4)
  [(.getCount ^List_1 lst)                       ; => 4
   (gs/invoke lst "Contains" 4)                  ; => true
   (gs/->clj (gs/->net :byte 200))])             ; => 200
```

### Native values in the callbacks

The conversion is chosen by the way the type argument is given:

- a native type (`:int`, `Integer`, ...): the function receives native values, and returns a native value for a result declared with the type variable;
- a wrapper class (`system.Int32`): the function receives and returns the wrappers, as before.

```clojure
;; native values: the type is a keyword
(gs/comparer :int (fn [x y] (compare y x)))
;; the wrappers: the type is the class
(gs/comparer system.Int32 (fn [x y] (compare (.getValue ^Int32 y) (.getValue ^Int32 x))))

;; a Func<int, bool>: the native boolean becomes the wrapper that the result of the delegate needs
(gs/delegate Func_2 [:int :boolean] (fn [x] (> x 1)))
```

The conversion is done once, when the object is created: the arguments declared with the type variable of a native type go through `->clj`, and the result, if declared with one (the `TResult` of `Func<T,TResult>`), through `->net`. The primitive results (`int` of `Compare`, `boolean` of `Predicate` and `EqualsGeneric`) are not affected. It applies to the methods declared by the class that is passed to `new-generic`: for a method inherited from a superclass with its own type variables nothing is converted.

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

## Generic methods with explicit type arguments

```clojure
(gs/invoke-generic cls method-name type-args result-class & args)
```

For most of the static generic methods, such as `Enumerable.Where` or `Concat`, .NET infers the type arguments from the arguments and [`invoke-static`](#the-invoke-and-invoke-static-functions) is enough. It is not enough when the type argument is not among the arguments: `Enumerable.Empty<T>()` has none, `OfType<TResult>(IEnumerable)` takes a non generic collection, `Task.FromException<TResult>(exception)` takes only the exception. `invoke-generic` gives the type arguments explicitly.

- `cls` is the reflected class of the method (`Enumerable`, `Task`); an `IllegalArgumentException` says so if it is not one.
- `type-args` are the type arguments of the method, one for each type parameter: classes or [native types](#the-native-types) (`[:int]`).
- `result-class` is the reflected class in which the result is wrapped, because the bridge gives the object of .NET and not a reflected one: `Task_1` for a `Task<T>`, and the implementation class for an interface (`IEnumerable_1Implementation` for an `IEnumerable<T>`). With `nil` the result is the object of the bridge as it is.
- The reflected arguments are passed to .NET as its objects; the delegates and the native values as they are.
- The methods that have a non generic twin with the same parameters, as `Task.FromException(exception)` and `Task.FromCanceled(token)`, do not need it: the generated code calls the right one, and the plain call works.
- A reflected class of an exception, such as `system.InvalidOperationException`, is the Java exception that an error of .NET becomes: it has no .NET object behind, and cannot be passed as an argument. A .NET exception is created with the bridge, and wrapped in a `NetException` (see the test `GenericMethodTypes`).

```clojure
(import '[system.collections.generic IEnumerable_1Implementation]
        '[system.linq Enumerable])

;; Enumerable.Empty<int>(): the type is not among the arguments
(let [empty (gs/invoke-generic Enumerable "Empty" [:int] IEnumerable_1Implementation)]
  (gs/invoke-static Enumerable "Count" empty))                       ; => 0

;; Enumerable.OfType<int>(IEnumerable): the elements of that type of a mixed list
(let [mixed (gs/new-list system.Object [(gs/->net :int 1) (system.Object.) (gs/->net :int 2)])
      ints  (gs/invoke-generic Enumerable "OfType" [:int] IEnumerable_1Implementation mixed)]
  (gs/invoke-static Enumerable "Count" ints))                        ; => 2
```

## Iterating the collections

The generated classes of the enumerable .NET types (`List_1`, `HashSet_1`, `Dictionary_2`, ...) are `java.lang.Iterable`: the Clojure functions on the sequences work on them with no helper.

```clojure
(let [lst (gs/new-list :int [1 2 3])]
  (count (seq lst))                    ; => 3
  (count (into [] lst))                ; => 3
  (reduce (fn [n _] (inc n)) 0 lst))   ; => 3, as map, doseq and the other sequence functions
```

- A dictionary gives one element for each entry. The order of a hash set or of a dictionary is not specified.
- `count` does not work directly on an `Iterable` that is not a `Collection`: use `(count (seq x))`, or `reduce`.
- A collection can be iterated more than once: each iteration asks .NET for a new enumerator.
- **Typed iteration.** The `asIterable` of an `IEnumerable_1` (see [`as-enumerable`](#linq)) gives the elements as the reflected class of the type argument: `(reduce (fn [sum ^Int32 item] (+ sum (.getValue item))) 0 (gs/invoke numbers "asIterable"))`. The `IEnumerable_1` itself is an `Iterable` too, with untyped elements. Both iterate the result of a LINQ query.
- **A failure of the .NET enumerator is an exception**, not the end of the elements: changing a list while it is iterated makes the loop fail with a `RuntimeException`, in the typed and in the untyped iteration.
- Each step of the iteration goes through the bridge: for a large collection, a query evaluated on the .NET side (see [LINQ](#linq)) is cheaper than a sequence built in Clojure.
- The Java `Iterator` follows its contract: `hasNext()` does not move the iterator, and `next()` works without a previous `hasNext()`. This needs the runtime embedded in JCOReflector 2.0.1.0: with the previous ones the enumerator was moved by `hasNext()`, and `seq` lost the first element.

### Java collections seen by .NET

```clojure
(gs/enumerable type-arg coll)

(gs/invoke lst "AddRange" (gs/enumerable :int [1 2 3]))
```

`enumerable` creates a `System.Collections.Generic.IEnumerable<T>` over a Java or Clojure collection, which .NET can enumerate: it is the argument that methods such as `AddRange` take.

- `coll` is any `Iterable`: a Clojure vector or sequence, a Java list. `type-arg` is the reflected class of the elements (`system.Int32`) or a native type (`:int`, `:string`); with a native type the items of `coll` are native values, converted to the wrapper when .NET enumerates them.
- .NET enumerates `coll` when the result is used, and can do it more than once: the same `enumerable` can be passed to two calls of `AddRange`.
- An exception thrown by `coll` reaches the .NET code that enumerates it, and so the caller of that code, with its message.

## LINQ

`System.Linq.Enumerable` is reflected as a class of static generic methods: `invoke-static` selects the overload and [`delegate`](#the-delegate-function) creates the delegates.

```clojure
(import '[system Func_2 UInt32]
        '[system.linq Enumerable])

(let [numbers (gs/new-list system.UInt32 (map #(gs/invoke-static UInt32 "Parse" (str %)) [1 2 3 4 5]))
      source  (gs/as-enumerable numbers)
      two     (gs/invoke-static UInt32 "Parse" "2")
      above   (gs/delegate Func_2 [system.UInt32 :boolean]
                           (fn [x] (pos? (.CompareTo ^UInt32 x two))))
      result  (gs/invoke-static Enumerable "Where" source above)]
  (gs/invoke-static Enumerable "Count" result))   ; => 3
```

- **The source** is an `IEnumerable_1`, which the collections do not implement directly: `(gs/as-enumerable coll)` gives the interface of the same .NET object (it wraps its `getJCOInstance` in an `IEnumerable_1Implementation`). A Java or Clojure collection becomes one with [`enumerable`](#java-collections-seen-by-net).
- **The delegates** have the element type among their type arguments: `Func_2 [system.UInt32 :boolean]` for a list of `UInt32`. The result of `Func<T,TResult>` is declared with the type variable `TResult`: with a native type, as `:boolean` or `:int`, the library converts the value of the Clojure function into the wrapper that .NET needs (see [Native values in the callbacks](#native-values-in-the-callbacks)).
- **The queries are lazy**: `Where` and `Select` return a sequence that .NET evaluates when it is enumerated, and that is when the Clojure functions run. `Count` and `ToList` of `Enumerable` evaluate the query on the .NET side, with no iteration from Java.
- **The overloads** `Where(Func_2)` and `Where(Func_3)`, where the second takes the index, have the same arity: the class of the delegate decides. A `nil` predicate matches both and is an error that lists them.
- **A delegate whose result is a type without a native Java counterpart**, such as `UInt32`, cannot return its value to .NET: the bridge reports `Non primitive convertible object`. A projection of `Select` is to a native type, as `:int`.

## Tasks

```clojure
(gs/await task)
(gs/await task timeout-ms)
(gs/->task future)
(gs/->task future type-arg)
```

The asynchronous .NET methods return a `Task` or a `Task<T>`. JCOReflector sees a task as a `CompletableFuture` (`NetTasks.toFuture`) and a Java future as a task (`NetTasks.toTask`); the two functions add what the Clojure code still has to do by hand with them.

- **`await`** waits for the task and gives its result: the native value if the type of the result is a native one (`Task<Int32>` gives `5`, as [`->clj`](#the-native-types)), `nil` for a task without a result. The failure of the task is thrown as the exception of its cause, a `NetTaskException` with the description of the .NET exception, and not as the `ExecutionException` that wraps it. The cancellation is a `CancellationException`, and with a timeout in milliseconds an expired wait is a `TimeoutException`. The future of `NetTasks.toFuture` is a `java.util.concurrent.Future`, so `deref` waits for it too.
- **`->task`** makes a task that completes as a future does. `future` is a `CompletableFuture` or any other `java.util.concurrent.Future`, such as the one of a Clojure `future`: the second is waited for by a thread of the common pool of Java. With `type-arg` the task has a result of that type (`Task<T>`, with a reflected class or a native type: with a native type the result of the future is a native value, converted with [`->net`](#the-native-types)); without it, no result. The failure of the future is the failure of the task, with the description of the Java exception, and the cancellation of the future is the cancellation of the task.
- **A continuation** implemented in Clojure is a delegate, created with [`delegate`](#the-delegate-function): `(gs/invoke task "ContinueWith" continuation)`. .NET calls it from a thread of its pool, so the dynamic bindings of the caller are not there, and the delegate has to stay referenced until the callback arrives.

```clojure
(import '[system Action_1]
        '[system.threading.tasks Task])

(gs/await (gs/invoke-static Task "Delay" 100))                       ; => nil
(gs/await (gs/invoke-static Task "FromResult" (gs/->net :int 5)))    ; => 5
(gs/await (gs/->task (future 7) :int))                               ; => 7

(let [done         (promise)
      continuation (gs/delegate Action_1 [Task] (fn [antecedent] (deliver done :finished)))]
  (gs/invoke (gs/invoke-static Task "Delay" 50) "ContinueWith" continuation)
  @done)                                                             ; => :finished
```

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
- **Type arguments are reflected classes.** Every type parameter is bounded by `IJCOBridgeReflected`, the marker interface of the generated classes, and this is what allows the type argument to cross the bridge. A plain Java type, such as `java.lang.String`, or a Java primitive cannot be a type argument as it is: the helpers accept it, or a keyword such as `:int`, and use the reflected wrapper in its place (see [The native types](#the-native-types)). A value type that has no Java equivalent, such as `UInt32`, is a generated class and can be a type argument; the wrappers of the other primitives are `system.Boolean`, `system.Byte`, `system.Char`, `system.Double`, `system.Int16`, `system.Int32`, `system.Int64` and `system.Single`, and `NetString` for the strings.
- **Raw types.** When a .NET type fixes a type argument that the bound does not allow (for example `KeyedCollection<string, TItem>`), the reference is generated without type arguments: the class is usable, but loses the type information on that reference.
- **Exceptions are not generic.** A .NET generic exception is generated as a plain class, and the member that would return the type parameter returns `IJCOBridgeReflected`.
- **`ref` and `out` parameters** are passed through `JCORefOut`, with an existing instance supplied by the caller. The result of the call comes back through that instance.
- **What is not reflected.** The `ref struct` types (`Span<T>`, ...), the "generic math" interfaces of `System.Numerics`, the members with a method-level type parameter, the static members that use a type parameter of the class, and the members that would collide after the erasure are not reflected, because Java has no way to represent them.
- **Constraints.** The `where` constraints of a .NET generic are not reflected: they are enforced by the CLR when the closed type is built, so a violation is reported at runtime.

The members of a class mirror the framework the artifact was generated from: a member that does not exist on .NET Framework, such as `Dictionary<TKey,TValue>.TryAdd`, is not offered by the `net462` artifact.

## Limits of the helper

- **The result of a delegate.** A delegate whose result is declared with a type parameter returns to .NET only the types that have a native Java counterpart (`:int`, `:string`, `:boolean`, ...): a wrapper of a type without one, such as `UInt32`, is not converted by the bridge. See [LINQ](#linq).
- **Constructors with arguments take reference types.** `new-generic` calls the constructor without arguments; [`new-generic-with`](#the-new-generic-with-function) reaches the ones with arguments, but only if their parameters are reference types: a primitive parameter, such as the capacity of `Dictionary<TKey,TValue>`, is not supported.
- **Plain type arguments only.** The generated `Signature` lists every type argument as a simple class, so a parameterized type argument (`List<List<Foo>>`) cannot be expressed. JCOReflector agrees: it throws an `IllegalArgumentException` ("unsupported generic argument") for anything that is not a plain class.
- **Overrides are selected by name.** If several overridable methods have the same name, the helper picks the first non-bridge one it finds in the hierarchy: one entry of `impls` cannot target a specific overload.
- **Overload resolution with the plain interop.** A call written with the plain interop, such as `(.Add lst x)`, can be bound by Clojure to a more specific overload than the one `javac` selects through the generic parameter (`Add(T)`): an explicit-interface `Add(...)`, which throws `UnsupportedOperationException`. Use [`invoke`](#the-invoke-and-invoke-static-functions), or hint the argument as `IJCOBridgeReflected` on a local (a hint on the constructor call itself, as in `^IJCOBridgeReflected (system.Object.)`, is ignored by the compiler).
- **`invoke` and equally specific overloads.** The method is selected by the classes of the arguments at runtime. If several overloads are applicable and none is more specific, for example `nil` for `Sort(Comparison_1)` or `Sort(IComparer_1)`, the call is an error that lists them: pass an instance of the intended class.
- **Instances only.** The helper does not make reachable the static members or the method-level type parameters that JCOReflector does not reflect.
- **It may change.** The helper is new and the generics support of JCOReflector is experimental.
