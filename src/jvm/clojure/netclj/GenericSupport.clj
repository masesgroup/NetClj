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

  Entry points: `new-generic`, `delegate` for the generic delegates, and `new-list`, `new-dictionary`
  and `new-hash-set` for the common collections. The namespace does not depend on any JCOReflector
  runtime (net462, net10.0, net11.0): it only needs the JVM and the ASM bundled with Clojure, and the
  collection classes are looked up by name when the constructors are called."
  (:import [clojure.asm ClassWriter Opcodes Type]
           [clojure.lang RT]
           [java.lang.reflect InvocationTargetException Method Modifier TypeVariable]))

(def ^:private cache (atom {}))
(def ^:private counter (atom 0))

(defn- internal-name ^String [^Class c]
  (.replace (.getName c) \. \/))

(defn- class-signature ^String [^Class super type-args]
  (str "L" (internal-name super)
       "<" (apply str (map #(str "L" (internal-name %) ";") type-args)) ">;"))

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

(defn- generate-class [^Class super type-args ^String cname method-names]
  (let [cw (ClassWriter. ClassWriter/COMPUTE_MAXS)]
    (.visit cw Opcodes/V1_8 (+ Opcodes/ACC_PUBLIC Opcodes/ACC_SUPER) cname
            (class-signature super type-args) (internal-name super) nil)
    (.visitEnd (.visitField cw Opcodes/ACC_PUBLIC "impl" "Lclojure/lang/IFn;" nil nil))
    (let [mv (.visitMethod cw Opcodes/ACC_PUBLIC "<init>" "()V" nil nil)]
      (.visitCode mv)
      (.visitVarInsn mv Opcodes/ALOAD 0)
      (.visitMethodInsn mv Opcodes/INVOKESPECIAL (internal-name super) "<init>" "()V" false)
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

(defn- generic-class ^Class [^Class super type-args method-names]
  (let [k [super (vec type-args) (vec (sort method-names))]]
    (or (get @cache k)
        (let [pkg   (package-name super)
              cname (str (when-not (empty? pkg) (str (.replace pkg \. \/) "/"))
                         "DynamicGenerated" (swap! counter inc))
              bytes (generate-class super type-args cname method-names)
              cls   (define-in-loader super cname bytes)]
          (swap! cache assoc k cls)
          cls))))

(defn new-generic
  "Creates an instance of an anonymous-like subclass of super parameterized with type-args
  (a vector of classes). impls maps a method name to the fn that implements it, e.g.
  {\"Invoke\" (fn [x y] 0)}; the fn receives the (boxed) arguments of the method."
  ([super type-args] (new-generic super type-args {}))
  ([^Class super type-args impls]
   (let [cls (generic-class super type-args (keys impls))
         obj (.newInstance (.getConstructor cls (into-array Class [])) (object-array 0))]
     (.set (.getField cls "impl") obj
           (fn [method-name args] (apply (get impls method-name) args)))
     obj)))

(def ^:private delegate-method "Invoke")

(defn delegate
  "Creates an instance of the generic delegate class `super` parameterized with `type-args` (a
  vector of classes), whose method Invoke calls the Clojure fn `f`:

    (delegate Comparison_1 [system.Object] (fn [a b] 0))

  It is `new-generic` with {\"Invoke\" f}: same cache, the fn receives the (boxed) arguments and its
  result is converted to the return type of Invoke (void, boolean, numbers and objects).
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

(defn- generic-add*
  "The public method Add of cls declared with type variables, Add(T) or Add(K, V): the one that javac
  selects through the generic parameters, and not an explicit-interface overload, which Clojure would
  prefer because it is more specific and which throws UnsupportedOperationException."
  ^Method [^Class cls]
  (or (->> (.getMethods cls)
           (filter (fn [^Method m]
                     (let [ptypes (.getGenericParameterTypes m)]
                       (and (= "Add" (.getName m))
                            (pos? (alength ptypes))
                            (every? #(instance? TypeVariable %) ptypes)))))
           first)
      (throw (IllegalArgumentException.
              (str "No Add method with generic parameters in " (.getName cls))))))

(def ^:private generic-add (memoize generic-add*))

(defn- add!
  "Calls the generic Add of coll; an exception of the .NET side is rethrown as it is."
  [coll & args]
  (try
    (.invoke ^Method (generic-add (class coll)) coll (object-array args))
    (catch InvocationTargetException e
      (throw (.getCause e)))))

(defn new-list
  "Creates a System.Collections.Generic.List<T>, where T is elem-class (a reflected class, for
  example system.Object or system.UInt32), optionally with the initial elements of the collection
  elems, whose items must be instances of reflected classes:

    (new-list system.Object)
    (new-list system.UInt32 [(UInt32/Parse \"1\") (UInt32/Parse \"2\")])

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
