;;  MIT License
;;
;;  Copyright (c) 2026-2027 MASES s.r.l.
;;
;;  Permission is hereby granted, free of charge, to any person obtaining a copy
;;  of this software and associated documentation files (the "Software"), to deal
;;  in the Software without restriction, including without limitation the rights
;;  to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
;;  copies of the Software, and to permit persons to whom the Software is
;;  furnished to do so, subject to the following conditions:
;;
;;  The above copyright notice and this permission notice shall be included in all
;;  copies or substantial portions of the Software.
;;
;;  THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
;;  IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
;;  FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
;;  AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
;;  LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
;;  OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
;;  SOFTWARE.

(ns netclj.GenericSupport
  "Clojure cannot declare `new List_1<T>() {}`: proxy and gen-class do not write the generic
  Signature attribute of the superclass, which is what JCOReflector reads to learn the type
  arguments. This namespace generates, at runtime, the same kind of class javac produces for
  an anonymous generic subclass: a public no-arg subclass whose Signature is
  Super<TypeArg1, ...>. Methods named in `impls` are overridden and forwarded to Clojure fns.

  Entry points: `new-generic` and `new-generic-with` (for the constructors that take arguments), `comparer`,
  `equality-comparer` and `disposable` for the interfaces implemented from Clojure, `delegate` for the generic delegates,
  `->net` and `->clj` for the native types (the type arguments can be given as `:int`, `:string`, ...),
  `as-enumerable` and `enumerable` for the IEnumerable<T> of a .NET collection and of a Java one,
  `await` and `->task` for the .NET tasks, `invoke-generic` for the generic methods with explicit type arguments, `new-list`, `new-dictionary`
  and `new-hash-set` for the common collections, and `invoke` and `invoke-static` to call the methods
  of the generic instances with the overload that javac would select. The namespace does not depend on any JCOReflector
  runtime (net462, net10.0, net11.0): it only needs the JVM and the ASM bundled with Clojure, and the
  collection classes are looked up by name when the constructors are called."
  (:refer-clojure :exclude [await])
  (:require [clojure.string :as string])
  (:import [clojure.asm ClassWriter Opcodes Type]
           [clojure.lang RT]
           [java.util.concurrent CompletableFuture ExecutionException TimeUnit]
           [java.util.function Function Supplier]
           [java.lang.reflect InvocationTargetException Method Modifier ParameterizedType TypeVariable]))

(def ^:private cache (atom {}))
(def ^:private counter (atom 0))

(defn- internal-name ^String [^Class c]
  (.replace (.getName c) \. \/))

(defn- class-signature ^String [^Class super type-args]
  (when (seq type-args)
    (str "L" (internal-name super)
         "<" (apply str (map #(str "L" (internal-name %) ";") type-args)) ">;")))

(defn- find-method
  "The overridable method called method-name in the superclass hierarchy."
  ^Method [^Class super ^String method-name]
  (let [candidates (->> (take-while some? (iterate #(.getSuperclass ^Class %) super))
                        (mapcat #(.getDeclaredMethods ^Class %))
                        (filter (fn [^Method m]
                                  (and (= method-name (.getName m))
                                       (not (Modifier/isStatic (.getModifiers m)))
                                       (not (Modifier/isFinal (.getModifiers m)))
                                       (or (Modifier/isPublic (.getModifiers m))
                                           (Modifier/isProtected (.getModifiers m)))))))
        real (remove (fn [^Method m] (or (.isBridge m) (.isSynthetic m))) candidates)]
    (or (first real) (first candidates)
        (throw (IllegalArgumentException.
                (str "No overridable method " method-name " in " (.getName super)))))))

(def ^:private box-owner
  {Type/BOOLEAN "java/lang/Boolean", Type/CHAR "java/lang/Character", Type/BYTE "java/lang/Byte",
   Type/SHORT "java/lang/Short", Type/INT "java/lang/Integer", Type/FLOAT "java/lang/Float",
   Type/LONG "java/lang/Long", Type/DOUBLE "java/lang/Double"})

(def ^:private number-method
  {Type/BYTE "byteValue", Type/SHORT "shortValue", Type/INT "intValue",
   Type/FLOAT "floatValue", Type/LONG "longValue", Type/DOUBLE "doubleValue"})

(defn- push-int [^clojure.asm.MethodVisitor mv n]
  (if (<= 0 n 5)
    (.visitInsn mv (+ Opcodes/ICONST_0 n))
    (.visitIntInsn mv Opcodes/BIPUSH n)))

(defn- emit-override [^ClassWriter cw ^String cname ^String method-name ^Method m]
  (let [arg-types (Type/getArgumentTypes m)
        ret (Type/getReturnType m)
        mv (.visitMethod cw Opcodes/ACC_PUBLIC method-name (Type/getMethodDescriptor m) nil nil)]
    (.visitCode mv)
    (.visitVarInsn mv Opcodes/ALOAD 0)
    (.visitFieldInsn mv Opcodes/GETFIELD cname "impl" "Lclojure/lang/IFn;")
    (.visitLdcInsn mv method-name)
    (push-int mv (count arg-types))
    (.visitTypeInsn mv Opcodes/ANEWARRAY "java/lang/Object")
    (loop [i 0 slot 1]
      (when (< i (count arg-types))
        (let [^Type t (nth arg-types i)
              sort (.getSort t)]
          (.visitInsn mv Opcodes/DUP)
          (push-int mv i)
          (.visitVarInsn mv (.getOpcode t Opcodes/ILOAD) slot)
          (when-let [owner (box-owner sort)]
            (.visitMethodInsn mv Opcodes/INVOKESTATIC owner "valueOf"
                              (str "(" (.getDescriptor t) ")L" owner ";") false))
          (.visitInsn mv Opcodes/AASTORE)
          (recur (inc i) (+ slot (.getSize t))))))
    (.visitMethodInsn mv Opcodes/INVOKEINTERFACE "clojure/lang/IFn" "invoke"
                      "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;" true)
    (let [sort (.getSort ret)]
      (cond
        (= sort Type/VOID)
        (do (.visitInsn mv Opcodes/POP)
            (.visitInsn mv Opcodes/RETURN))

        (or (= sort Type/BOOLEAN) (= sort Type/CHAR))
        (let [owner (box-owner sort)]
          (.visitTypeInsn mv Opcodes/CHECKCAST owner)
          (.visitMethodInsn mv Opcodes/INVOKEVIRTUAL owner
                            (if (= sort Type/BOOLEAN) "booleanValue" "charValue")
                            (str "()" (.getDescriptor ret)) false)
          (.visitInsn mv (.getOpcode ret Opcodes/IRETURN)))

        (number-method sort)
        (do (.visitTypeInsn mv Opcodes/CHECKCAST "java/lang/Number")
            (.visitMethodInsn mv Opcodes/INVOKEVIRTUAL "java/lang/Number" (number-method sort)
                              (str "()" (.getDescriptor ret)) false)
            (.visitInsn mv (.getOpcode ret Opcodes/IRETURN)))

        :else
        (do (when-not (= "java/lang/Object" (.getInternalName ret))
              (.visitTypeInsn mv Opcodes/CHECKCAST (.getInternalName ret)))
            (.visitInsn mv Opcodes/ARETURN))))
    (.visitMaxs mv 0 0)
    (.visitEnd mv)))

(defn- generate-class [^Class super type-args ^String cname method-names ctor-types]
  (let [cw (ClassWriter. ClassWriter/COMPUTE_MAXS)]
    (.visit cw Opcodes/V1_8 (+ Opcodes/ACC_PUBLIC Opcodes/ACC_SUPER) cname
            (class-signature super type-args) (internal-name super) nil)
    (.visitEnd (.visitField cw Opcodes/ACC_PUBLIC "impl" "Lclojure/lang/IFn;" nil nil))
    (let [descriptor (Type/getMethodDescriptor Type/VOID_TYPE (into-array Type (map #(Type/getType ^Class %) ctor-types)))
          mv (.visitMethod cw Opcodes/ACC_PUBLIC "<init>" descriptor nil nil)]
      (.visitCode mv)
      (.visitVarInsn mv Opcodes/ALOAD 0)
      ;; only reference types: each takes one slot
      (dotimes [i (count ctor-types)]
        (.visitVarInsn mv Opcodes/ALOAD (inc i)))
      (.visitMethodInsn mv Opcodes/INVOKESPECIAL (internal-name super) "<init>" descriptor false)
      (.visitInsn mv Opcodes/RETURN)
      (.visitMaxs mv 0 0)
      (.visitEnd mv))
    (doseq [mname method-names]
      (emit-override cw cname mname (find-method super mname)))
    (.visitEnd cw)
    (.toByteArray cw)))

(defn- define-in-loader
  "Defines the class in the class loader (and package) of super, so that it can be resolved by
  name from the JVM. Java 9+: Lookup.defineClass. Java 8: ClassLoader.defineClass by reflection."
  ^Class [^Class super ^String cname ^bytes bytes]
  (let [binary-name (.replace cname \/ \.)
        byte-array-class (Class/forName "[B")]
    (try
      (let [pli    (.getMethod java.lang.invoke.MethodHandles "privateLookupIn"
                               (into-array Class [Class java.lang.invoke.MethodHandles$Lookup]))
            lookup (.invoke pli nil (object-array [super (java.lang.invoke.MethodHandles/lookup)]))
            dc     (.getMethod java.lang.invoke.MethodHandles$Lookup "defineClass"
                               (into-array Class [byte-array-class]))]
        (.invoke dc lookup (object-array [bytes])))
      (catch NoSuchMethodException _
        (let [dc (doto (.getDeclaredMethod ClassLoader "defineClass"
                                           (into-array Class [String byte-array-class
                                                              Integer/TYPE Integer/TYPE]))
                   (.setAccessible true))]
          (.invoke dc (.getClassLoader super)
                   (object-array [binary-name bytes (int 0) (int (alength bytes))])))))))

(defn- package-name
  "Package of a class, derived from its name (Class.getPackageName is Java 9+)."
  ^String [^Class c]
  (let [n (.getName c)
        i (.lastIndexOf n ".")]
    (if (neg? i) "" (subs n 0 i))))

(defn- generic-class ^Class [^Class super type-args method-names ctor-types]
  (let [k [super (vec type-args) (vec (sort method-names)) (vec ctor-types)]]
    (or (get @cache k)
        (let [pkg   (package-name super)
              cname (str (when-not (empty? pkg) (str (.replace pkg \. \/) "/"))
                         "DynamicGenerated" (swap! counter inc))
              bytes (generate-class super type-args cname method-names ctor-types)
              cls   (define-in-loader super cname bytes)]
          (swap! cache assoc k cls)
          cls))))

(declare class-by-name resolve-type-args invoke invoke-static native-variables native-impl)

(defn new-generic
  "Creates an instance of an anonymous-like subclass of super parameterized with type-args
  (a vector of classes). impls maps a method name to the fn that implements it, e.g.
  {\"Invoke\" (fn [x y] 0)}; the fn receives the (boxed) arguments of the method."
  ([super type-args] (new-generic super type-args {}))
  ([^Class super type-args impls]
   (let [cls     (generic-class super (resolve-type-args type-args) (keys impls) [])
         natives (native-variables super type-args)
         wrapped (into {} (map (fn [[method-name f]]
                                 [method-name (native-impl (find-method super method-name) natives f)])
                               impls))
         obj     (.newInstance (.getConstructor cls (into-array Class [])) (object-array 0))]
     (.set (.getField cls "impl") obj
           (fn [method-name args] (apply (get wrapped method-name) args)))
     obj)))

(defn new-generic-with
  "As new-generic, for a constructor of super that takes arguments: ctor-types are the classes of its
  parameters, as the erased signature declares them (interfaces and classes, not the type variables),
  and ctor-args the values:

    (new-generic-with List_1 [system.Object] [IEnumerable_1] [enumerable])

  Only reference types are supported. IllegalArgumentException if the constructor does not exist, or
  if the number of the arguments is not the one of the types."
  [^Class super type-args ctor-types ctor-args]
  (when (some #(.isPrimitive ^Class %) ctor-types)
    (throw (IllegalArgumentException.
            (str "The constructor parameters must be reference types: " (vec ctor-types)))))
  (when-not (= (count ctor-types) (count ctor-args))
    (throw (IllegalArgumentException.
            (str "Expected " (count ctor-types) " constructor arguments, got " (count ctor-args)))))
  (try
    (.getDeclaredConstructor super (into-array Class ctor-types))
    (catch NoSuchMethodException _
      (throw (IllegalArgumentException.
              (str "No constructor " (.getSimpleName super) (vec (map #(.getSimpleName ^Class %) ctor-types))
                   " in " (.getName super))))))
  (let [cls (generic-class super (resolve-type-args type-args) [] ctor-types)]
    (.newInstance (.getConstructor cls (into-array Class ctor-types)) (object-array ctor-args))))

(def ^:private delegate-method "Invoke")

(defn delegate
  "Creates an instance of the generic delegate class `super` parameterized with `type-args` (a
  vector of classes), whose method Invoke calls the Clojure fn `f`:

    (delegate Comparison_1 [system.Object] (fn [a b] 0))

  It is `new-generic` with {\"Invoke\" f}: same cache, the fn receives the (boxed) arguments and its
  result is converted to the return type of Invoke (void, boolean, numbers and objects).
  With native type arguments (`:int`, `:boolean`, ...) `f` receives native values, and returns the native
  value for the result declared with a type variable: (delegate Func_2 [:int :boolean] (fn [x] (> x 1))).
  IllegalArgumentException if `f` is not a function or `super` has no overridable Invoke method."
  [^Class super type-args f]
  (when-not (ifn? f)
    (throw (IllegalArgumentException.
            (str "The implementation of " delegate-method " must be a function, got " (class f)))))
  (new-generic super type-args {delegate-method f}))

(defn- class-by-name ^Class [^String class-name]
  (try
    (RT/classForName class-name)
    (catch ClassNotFoundException e
      (throw (IllegalArgumentException.
              (str "Class " class-name " not found: is the JCOReflector artifact of the runtime in the classpath?")
              e)))))

(def ^:private native-types
  "The native types of the generics: the reflected wrapper that JCOReflector generates for each of them."
  {:int     "system.Int32"
   :long    "system.Int64"
   :short   "system.Int16"
   :byte    "system.Byte"
   :double  "system.Double"
   :single  "system.Single"
   :float   "system.Single"
   :boolean "system.Boolean"
   :char    "system.Char"
   :string  "org.mases.jcobridge.netreflection.NetString"})

(def ^:private java-native-types
  "The Java classes of the native types that have a wrapper (System.Byte is unsigned: use :byte)."
  {"java.lang.Integer"   "system.Int32"
   "java.lang.Long"      "system.Int64"
   "java.lang.Short"     "system.Int16"
   "java.lang.Double"    "system.Double"
   "java.lang.Float"     "system.Single"
   "java.lang.Boolean"   "system.Boolean"
   "java.lang.Character" "system.Char"
   "java.lang.String"    "org.mases.jcobridge.netreflection.NetString"})

(def ^:private native-wrapper-names (set (vals native-types)))

(defn- native-wrapper? [^Class c]
  (contains? native-wrapper-names (.getName c)))

(defn- resolve-type-arg
  "A type argument as a class: a keyword of the native types (:int, :string, ...) or the Java class of a
  native type (Integer, String, ...) gives the reflected wrapper; any other class stays as it is."
  ^Class [t]
  (cond
    (keyword? t) (class-by-name
                  (or (get native-types t)
                      (throw (IllegalArgumentException.
                              (str "Unknown native type " t ": " (string/join ", " (sort (keys native-types))))))))
    (class? t)   (if-let [wrapper (get java-native-types (.getName ^Class t))]
                   (class-by-name wrapper)
                   t)
    :else        (throw (IllegalArgumentException.
                         (str "A type argument must be a class or a keyword of the native types, got " (pr-str t))))))

(defn- resolve-type-args [type-args]
  (mapv resolve-type-arg type-args))

(def ^:private reflected-class
  (delay (class-by-name "org.mases.jcobridge.netreflection.IJCOBridgeReflected")))

(defn- reflected? [v]
  (and (some? v) (.isInstance ^Class @reflected-class v)))

(defn- integral? [v]
  (or (instance? Long v) (instance? Integer v) (instance? Short v) (instance? Byte v)))

(defn- native-convertible?
  "True if the native value v can become an instance of the wrapper w (the range is checked by the conversion)."
  [^Class w v]
  (case (.getName w)
    ("system.Int32" "system.Int64" "system.Int16" "system.Byte") (integral? v)
    ("system.Double" "system.Single") (instance? Number v)
    "system.Boolean" (instance? Boolean v)
    "system.Char" (instance? Character v)
    "org.mases.jcobridge.netreflection.NetString" (instance? String v)
    false))

(defn- native->wrapper
  "The instance of the wrapper w for the native value v: IllegalArgumentException if it is not a value of
  that type or if it is out of range."
  [^Class w v]
  (when-not (native-convertible? w v)
    (throw (IllegalArgumentException.
            (str "Cannot convert " (pr-str v) " (" (.getName (class v)) ") to " (.getName w)))))
  (invoke-static w "valueOf"
                 (case (.getName w)
                   "system.Byte" (if (<= 0 (long v) 255)
                                   (unchecked-byte v)
                                   (throw (IllegalArgumentException.
                                           (str "Value out of range for System.Byte (0-255): " v))))
                   ("system.Int32" "system.Int64" "system.Int16") (long v)
                   "system.Single" (float v)
                   "system.Double" (double v)
                   v)))

(defn ->net
  "The reflected wrapper of the native value x for the native type t (:int, :string, ... or the Java
  class): (->net :int 42). A value that is already reflected is returned as it is. An
  IllegalArgumentException if t is not a native type, or x is not a value of it."
  [t x]
  (let [w (resolve-type-arg t)]
    (cond
      (not (native-wrapper? w)) (throw (IllegalArgumentException. (str (.getName w) " is not a native type")))
      (reflected? x) x
      :else (native->wrapper w x))))

(defn ->clj
  "The Clojure value of x if it is the wrapper of a native type, otherwise x itself. System.Byte, which is
  unsigned, gives a number from 0 to 255; System.Single gives a double."
  [x]
  (if (and (reflected? x) (native-wrapper? (class x)))
    (let [v (invoke x "getValue")]
      (case (.getName (class x))
        "system.Byte" (bit-and 0xFF (long v))
        "system.Single" (double v)
        v))
    x))

(defn- type-bindings
  "The actual type arguments of the class generated by new-generic: the map from the type variable of the
  generic class to the class."
  [^Class cls]
  (let [g (.getGenericSuperclass cls)]
    (if (instance? ParameterizedType g)
      (zipmap (.getTypeParameters ^Class (.getRawType ^ParameterizedType g))
              (.getActualTypeArguments ^ParameterizedType g))
      {})))

(defn- native-target
  "The wrapper of the native type that the parameter i of m takes: it is declared with a type variable
  that is bound to one of them."
  [^Method m i bindings]
  (let [t (aget (.getGenericParameterTypes m) i)]
    (when (instance? TypeVariable t)
      (let [b (get bindings t)]
        (when (and (instance? Class b) (native-wrapper? b)) b)))))

(defn- native-requested?
  "True if the type argument t was given as a native type: a keyword or the Java class of a native type."
  [t]
  (or (keyword? t)
      (and (class? t) (contains? java-native-types (.getName ^Class t)))))

(defn- native-variables
  "The map from the type variable of super to the wrapper class, for the type arguments that were given
  as native types."
  [^Class super type-args]
  (into {} (keep-indexed (fn [i t]
                           (when (native-requested? t)
                             [(aget (.getTypeParameters super) i) (resolve-type-arg t)]))
                         type-args)))

(defn- native-impl
  "The fn that .NET calls for the method m, which runs f with native values: the arguments declared with the
  type variable of a native type are converted to Clojure values, and the result, if m returns one, to
  the wrapper. If m has none of them, f is returned as it is."
  [^Method m natives f]
  (let [params  (mapv #(contains? natives %) (.getGenericParameterTypes m))
        result  (get natives (.getGenericReturnType m))]
    (if-not (or (some true? params) result)
      f
      (fn [& args]
        (let [value (apply f (map (fn [native? a] (if native? (->clj a) a)) params args))]
          (if result (->net result value) value))))))

(defn- arg-matches?
  "True if the value a can be passed to a parameter of type p. Numbers are accepted for the primitive
  parameters, as Clojure does: the integral ones only from integral values."
  [^Class p a]
  (cond
    (nil? a) (not (.isPrimitive p))
    (.isPrimitive p) (condp identical? p
                       Boolean/TYPE (instance? Boolean a)
                       Character/TYPE (instance? Character a)
                       Double/TYPE (instance? Number a)
                       Float/TYPE (instance? Number a)
                       (or (instance? Long a) (instance? Integer a) (instance? Short a) (instance? Byte a)))
    :else (.isAssignableFrom p (class a))))

(defn- in-range
  "The integral value v as a long, if it is between lo and hi (inclusive): IllegalArgumentException
  otherwise, as the Clojure casts to short and byte do, but not the one to int, which throws an
  ArithmeticException."
  [what lo hi v]
  (let [n (long v)]
    (if (<= lo n hi)
      n
      (throw (IllegalArgumentException. (str "Value out of range for " what ": " v))))))

(defn- coerce-arg
  "The value a in the form that Method.invoke needs for a parameter of type p."
  [^Class p a]
  (condp identical? p
    Integer/TYPE (int (in-range "int" Integer/MIN_VALUE Integer/MAX_VALUE a))
    Long/TYPE (long a)
    Short/TYPE (short (in-range "short" Short/MIN_VALUE Short/MAX_VALUE a))
    Byte/TYPE (byte (in-range "byte" Byte/MIN_VALUE Byte/MAX_VALUE a))
    Double/TYPE (double a)
    Float/TYPE (float a)
    a))

(defn- arg-ok?
  "True if the value a can be passed to the parameter i of m: it matches the class, or it is a native value
  for a parameter declared with the type variable of a native type."
  [^Method m i ^Class p a bindings]
  (or (arg-matches? p a)
      (boolean (when-let [w (native-target m i bindings)]
                 (and (some? a) (not (reflected? a)) (native-convertible? w a))))))

(defn- convert-arg
  "The value a in the form that Method.invoke needs for the parameter i of m."
  [^Method m i ^Class p a bindings]
  (if-let [w (when (and (some? a) (not (reflected? a)) (not (arg-matches? p a)))
               (native-target m i bindings))]
    (native->wrapper w a)
    (coerce-arg p a)))

(defn- applicable? [^Method m args bindings]
  (let [ptypes (.getParameterTypes m)]
    (and (= (alength ptypes) (count args))
         (every? true? (map-indexed (fn [i [p a]] (arg-ok? m i p a bindings))
                                    (map vector ptypes args))))))

(defn- uses-type-variable?
  "True if a parameter of m is declared with a type variable, as Add(T) or Add(K, V)."
  [^Method m]
  (boolean (some #(instance? TypeVariable %) (.getGenericParameterTypes m))))

(defn- more-specific? [^Method a ^Method b]
  (every? true? (map (fn [^Class pa ^Class pb] (.isAssignableFrom pb pa))
                     (.getParameterTypes a) (.getParameterTypes b))))

(defn- methods-named [^Class cls ^String method-name static?]
  (->> (.getMethods cls)
       (filter (fn [^Method m]
                 (and (= method-name (.getName m))
                      (= static? (Modifier/isStatic (.getModifiers m)))
                      (not (.isBridge m))
                      (not (.isSynthetic m)))))))

(defn- describe-args [args]
  (str "(" (string/join ", " (map #(if (nil? %) "null" (.getName (class %))) args)) ")"))

(defn- select-method
  "The overload that javac would select: among the applicable methods, the ones declared with the type
  variables of the class (Add(T)) win over the ones that Clojure would find more specific because of the
  erasure, such as the explicit-interface Add(...) that throws UnsupportedOperationException; then the
  most specific one is taken."
  ^Method [^Class cls ^String method-name static? args]
  (let [named      (methods-named cls method-name static?)
        bindings   (type-bindings cls)
        candidates (vec (filter #(applicable? % args bindings) named))
        generic    (filterv uses-type-variable? candidates)
        pool       (if (seq generic) generic candidates)
        best       (filterv (fn [m] (every? #(or (identical? m %) (more-specific? m %)) pool)) pool)
        listing    (fn [ms] (string/join "; " (map #(.toGenericString ^Method %) ms)))]
    (cond
      (empty? candidates)
      (throw (IllegalArgumentException.
              (str "No applicable method " method-name (describe-args args) " in " (.getName cls)
                   ". Methods with that name: " (if (seq named) (listing named) "none"))))
      (= 1 (count best)) (first best)
      :else
      (throw (IllegalArgumentException.
              (str "Ambiguous call " method-name (describe-args args) " in " (.getName cls)
                   ". Candidates: " (listing pool)))))))

(def ^:private method-cache (atom {}))

(defn- resolve-method ^Method [^Class cls ^String method-name static? args]
  (let [k [cls static? method-name (mapv #(when (some? %) (class %)) args)]]
    (or (get @method-cache k)
        (let [m (select-method cls method-name static? args)]
          (swap! method-cache assoc k m)
          m))))

(defn- call-method
  "Calls m: an exception of the .NET side is rethrown as it is."
  [^Method m target args bindings]
  (try
    (.invoke m target (object-array (map-indexed (fn [i [p a]] (convert-arg m i p a bindings))
                                                 (map vector (.getParameterTypes m) args))))
    (catch InvocationTargetException e
      (throw (.getCause e)))))

(defn invoke
  "Calls the instance method method-name of obj with the overload that javac would select, which
  Clojure cannot find because it sees only the erased signatures:

    (invoke lst \"Add\" (system.Object.))   ; no type hint on the argument
    (invoke lst \"Sort\" comparison)        ; no reflection by hand
    (invoke lst \"Insert\" 0 x)             ; a Clojure number for an int parameter
    (invoke ints \"Add\" 5)                 ; the list of :int takes a native value for the type variable

  When the class has native types as type arguments (a list of :int), a native value is accepted for the
  parameters declared with the type variable, and converted to the wrapper. The method is selected by
  the number and by the classes of the arguments (nil matches any reference type), then cached: the same call shape does not search it again. An
  IllegalArgumentException lists the candidates if no method is applicable or if the call is
  ambiguous. The value returned is the one of the method, nil for void."
  [obj method-name & args]
  (when (nil? obj)
    (throw (IllegalArgumentException. (str "Cannot call " method-name " on nil"))))
  (let [cls (class obj)]
    (call-method (resolve-method cls method-name false args) obj args (type-bindings cls))))

(defn invoke-static
  "Like invoke, for a static method of the class cls: (invoke-static UInt32 \"Parse\" \"7\")."
  [^Class cls method-name & args]
  (call-method (resolve-method cls method-name true args) nil args {}))

(defn- add!
  "Adds the elements to a generic collection with its generic Add."
  [coll & args]
  (apply invoke coll "Add" args))

(defn new-list
  "Creates a System.Collections.Generic.List<T>, where T is elem-class (a reflected class, for
  example system.Object or system.UInt32, or a native type: :int, :string, ...), optionally with the
  initial elements of the collection elems, whose items must be instances of reflected classes, or
  native values if T is a native type:

    (new-list system.Object)
    (new-list system.UInt32 [(UInt32/Parse \"1\") (UInt32/Parse \"2\")])
    (new-list :int [1 2 3])

  The result is a List_1: hint it as such to call its methods."
  ([elem-class]
   (new-generic (class-by-name "system.collections.generic.List_1") [elem-class]))
  ([elem-class elems]
   (let [lst (new-list elem-class)]
     (doseq [e elems] (add! lst e))
     lst)))

(defn new-hash-set
  "Creates a System.Collections.Generic.HashSet<T>, where T is elem-class, optionally with the
  initial elements elems: (new-hash-set system.Object [a b]). The elements follow the rules of
  new-list, and the result is a HashSet_1."
  ([elem-class]
   (new-generic (class-by-name "system.collections.generic.HashSet_1") [elem-class]))
  ([elem-class elems]
   (let [hs (new-hash-set elem-class)]
     (doseq [e elems] (add! hs e))
     hs)))

(defn new-dictionary
  "Creates a System.Collections.Generic.Dictionary<TKey, TValue>, where TKey is key-class and
  TValue is value-class, optionally with the initial entries: a map or a sequence of [key value]
  pairs, whose keys and values must be instances of reflected classes:

    (new-dictionary system.Object system.Object [[k1 v1] [k2 v2]])

  The result is a Dictionary_2."
  ([key-class value-class]
   (new-generic (class-by-name "system.collections.generic.Dictionary_2") [key-class value-class]))
  ([key-class value-class entries]
   (let [dict (new-dictionary key-class value-class)]
     (doseq [[k v] entries] (add! dict k v))
     dict)))

(defn- check-fn [what f]
  (when-not (ifn? f)
    (throw (IllegalArgumentException.
            (str "The implementation of " what " must be a function, got " (class f))))))

(defn comparer
  "Creates a System.Collections.Generic.IComparer<T> implemented by the Clojure fn f, where T is type-arg
  (a reflected class, for example system.Int32, or a native type: :int). f receives the two values, as
  instances of the reflected class, or as native values if the type is a native one, and returns a number:
  negative, zero or positive.

    (comparer system.Int32 (fn [x y] (compare (.getValue ^Int32 y) (.getValue ^Int32 x))))

  The result is an IComparer_1 to pass to the .NET methods that take it (Sort), and is AutoCloseable:
  with-open closes it at the end of the use. Do not close it while .NET still uses it."
  [type-arg f]
  (check-fn "Compare" f)
  (new-generic (class-by-name "system.collections.generic.IComparer_1Listener") [type-arg] {"Compare" f}))

(defn equality-comparer
  "Creates a System.Collections.Generic.IEqualityComparer<T> implemented by the Clojure fns equals-fn
  (two values, returns a boolean) and hash-fn (one value, returns an int), where T is type-arg. The values
  are instances of the reflected class, or native values if type-arg is a native type (:string). It is the IEqualityComparer_1 to pass to the constructors that
  take it: see new-generic-with.

    (new-generic-with Dictionary_2 [NetString Int32] [IEqualityComparer_1]
                      [(equality-comparer NetString eq-fn hash-fn)])

  It is AutoCloseable, as comparer."
  [type-arg equals-fn hash-fn]
  (check-fn "EqualsGeneric" equals-fn)
  (check-fn "GetHashCode" hash-fn)
  (new-generic (class-by-name "system.collections.generic.IEqualityComparer_1Listener") [type-arg]
               {"EqualsGeneric" equals-fn "GetHashCode" hash-fn}))

(defn disposable
  "Creates a System.IDisposable whose Dispose calls the Clojure fn f, with no arguments. The result is
  an IDisposableListener, AutoCloseable as comparer; the interface for .NET is its getJCOInstance."
  [f]
  (check-fn "Dispose" f)
  (new-generic (class-by-name "system.IDisposableListener") [] {"Dispose" f}))

(defn- new-reflected
  "An instance of the reflected class cls for the object jco of the bridge: its constructor that takes it."
  [^Class cls jco]
  (let [ctor (or (first (filter (fn [^java.lang.reflect.Constructor c]
                                  (let [params (.getParameterTypes c)]
                                    (and (= 1 (alength params))
                                         (.isAssignableFrom ^Class (aget params 0) (class jco)))))
                                (.getConstructors cls)))
                 (throw (IllegalArgumentException.
                         (str "No constructor of " (.getName cls) " takes the object of the bridge"))))]
    (.newInstance ^java.lang.reflect.Constructor ctor (object-array [jco]))))

(defn as-enumerable
  "The System.Collections.Generic.IEnumerable<T> interface of the .NET collection coll, as the methods of
  System.Linq.Enumerable take it: the collections extend NetObjectEnumerable and do not implement
  IEnumerable_1. It wraps the JCO instance of coll in an IEnumerable_1Implementation.

    (invoke-static Enumerable \"Where\" (as-enumerable lst) predicate)

  The result is an Iterable, as the collections; its asIterable gives a typed iteration."
  [coll]
  (new-reflected (class-by-name "system.collections.generic.IEnumerable_1Implementation")
                 (invoke coll "getJCOInstance")))

(defn enumerable
  "A System.Collections.Generic.IEnumerable<T> over the Java or Clojure collection coll (an Iterable), where
  T is type-arg: a reflected class, or a native type (:int, :string, ...), and then the items of coll are
  native values.

    (invoke lst \"AddRange\" (enumerable :int [1 2 3]))

  .NET enumerates coll when the result is used, and can do it more than once. An exception thrown by coll
  reaches the .NET code that enumerates, and so its caller."
  [type-arg coll]
  (let [t     (resolve-type-arg type-arg)
        items (if (native-wrapper? t) (map #(->net t %) coll) coll)]
    (new-generic-with (class-by-name "system.collections.generic.IEnumerable_1Listener")
                      [type-arg] [Iterable] [items])))

(def ^:private net-tasks
  (delay (class-by-name "org.mases.jcobridge.netreflection.NetTasks")))

(defn await
  "Waits for the .NET task (a Task or a Task_1) and gives its result: the native value if the type of the
  result is a native one (->clj), nil for a task that has no result.

    (await task)
    (await task 1000)        ; with a timeout in milliseconds

  The failure of the task is thrown as the exception of its cause (a NetTaskException with the description
  of the .NET exception), not as the ExecutionException that wraps it; the cancellation is a
  CancellationException and the timeout a TimeoutException. It uses NetTasks.toFuture: a Clojure
  deref of that future waits as well."
  ([task] (await task nil))
  ([task timeout-ms]
   (let [^CompletableFuture future (invoke-static @net-tasks "toFuture" task)
         result (try
                  (if timeout-ms
                    (.get future (long timeout-ms) TimeUnit/MILLISECONDS)
                    (.get future))
                  (catch ExecutionException e
                    (throw (or (.getCause e) e))))]
     (->clj result))))

(defn- completable ^CompletableFuture [f]
  (cond
    (instance? CompletableFuture f) f
    (instance? java.util.concurrent.Future f) (CompletableFuture/supplyAsync (reify Supplier (get [_] @f)))
    :else (throw (IllegalArgumentException. (str "Expected a future, got " (pr-str (class f)))))))

(defn ->task
  "A .NET task that completes as the future does. future is a CompletableFuture or any other
  java.util.concurrent.Future, such as the one of a Clojure future. With type-arg the task has a
  result of that type (Task<T>), where T is a reflected class or a native type: with a native type the
  result of the future is a native value, converted with ->net.

    (->task (CompletableFuture/completedFuture 42) :int)

  Without type-arg the task has no result. The failure of the future is the failure of the task, and
  its cancellation the cancellation of the task."
  ([future]
   (invoke-static @net-tasks "toTask" (completable future)))
  ([future type-arg]
   (let [t  (resolve-type-arg type-arg)
         cf (completable future)
         cf (if (native-wrapper? t)
              (.thenApply cf (reify Function (apply [_ v] (->net t v))))
              cf)]
     (invoke-static @net-tasks "toTask" cf t))))

(def ^:private net-generic-method
  (delay (class-by-name "org.mases.jcobridge.netreflection.NetGenericMethod")))

(def ^:private delegate-base
  (delay (try (class-by-name "org.mases.jcobridge.JCDelegate")
              (catch IllegalArgumentException _ nil))))

(defn- reflected-field [^Class cls field]
  (try
    (.get (.getField cls field) nil)
    (catch NoSuchFieldException _
      (throw (IllegalArgumentException.
              (str (.getName cls) " is not a reflected class: it has no " field " field"))))))

(defn- bridge-arg
  "The argument as the bridge takes it: the object of .NET for a reflected value, the delegate and the
  native values as they are."
  [a]
  (cond
    (nil? a) nil
    (and @delegate-base (.isInstance ^Class @delegate-base a)) a
    (reflected? a) (invoke a "getJCOInstance")
    :else a))

(defn invoke-generic
  "Calls the static generic method method-name of the reflected class cls with the type arguments type-args
  (classes or native types), for the methods whose type arguments .NET cannot infer from the arguments:

    (invoke-generic Enumerable \"Empty\" [:int] IEnumerable_1Implementation)
    (invoke-generic Task \"FromException\" [:int] Task_1 exception)

  result-class is the reflected class in which the result is wrapped (the implementation class, for an
  interface); with nil the result is the object of the bridge. The reflected arguments are passed as
  .NET objects. The methods whose type arguments are inferred, and those that have a non generic twin
  (Task.FromException), do not need it: invoke-static and the plain calls work."
  [^Class cls method-name type-args result-class & args]
  (let [types  (into-array Class (resolve-type-args type-args))
        handle (invoke-static @net-generic-method "invokeWithTypes"
                              (reflected-field cls "className")
                              (reflected-field cls "assemblyFullName")
                              method-name
                              types
                              (object-array (map bridge-arg args)))]
    (if (and result-class (some? handle))
      (new-reflected result-class handle)
      handle)))
