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

(ns generics.GenericNativeTypes
  (:gen-class)
  (:require [netclj.GenericSupport :as gs]
            [netclj.NetClj :as netclj])
  (:import [java.lang.reflect ParameterizedType]
           [org.mases.jcobridge.netreflection NetString]
           [system Console Environment Int32]
           [system.collections.generic Dictionary_2 HashSet_1 List_1]))

(defn- assert-equals [what expected actual]
  (when-not (= expected actual)
    (throw (AssertionError. (str what ": expected " expected ", was " actual)))))

(defn- assert-illegal-argument [what thunk]
  (try
    (thunk)
    (throw (AssertionError. (str what " must throw IllegalArgumentException")))
    (catch IllegalArgumentException _ nil)))

(defn- type-argument [coll]
  (let [^ParameterizedType signature (.getGenericSuperclass (class coll))]
    (aget (.getActualTypeArguments signature) 0)))

;; The native types as type arguments: a keyword gives the reflected wrapper, the initial elements are
;; native values.
(defn- test-keywords-as-type-arguments []
  (assert-equals "list of :int" 3 (.getCount ^List_1 (gs/new-list :int [1 2 3])))
  (assert-equals "list of :string" 2 (.getCount ^List_1 (gs/new-list :string ["a" "b"])))
  (assert-equals "hash set of :long" 3 (.getCount ^HashSet_1 (gs/new-hash-set :long [1 2 3])))
  (assert-equals "dictionary of :string and :int" 2
                 (.getCount ^Dictionary_2 (gs/new-dictionary :string :int {"a" 1 "b" 2}))))

(defn- test-java-classes-as-type-arguments []
  (assert-equals "list of Integer" 2 (.getCount ^List_1 (gs/new-list Integer [1 2])))
  (assert-equals "list of String" 2 (.getCount ^List_1 (gs/new-list String ["a" "b"]))))

;; What JCOBridge reads is the signature of the generated class: it names the wrapper.
(defn- test-the-signature-has-the-wrapper []
  (assert-equals "type argument of :int" Int32 (type-argument (gs/new-list :int)))
  (assert-equals "type argument of :string" NetString (type-argument (gs/new-list :string)))
  (assert-equals "type argument of Integer" Int32 (type-argument (gs/new-list Integer))))

;; invoke converts a native value for the parameters declared with the type variable.
(defn- test-invoke-converts-native-arguments []
  (let [lst (gs/new-list :int [1 2 3])]
    (gs/invoke lst "Add" 4)
    (assert-equals "count after Add" 4 (.getCount ^List_1 lst))
    (assert-equals "Contains of a value that is in" true (gs/invoke lst "Contains" 4))
    (assert-equals "Contains of a value that is not in" false (gs/invoke lst "Contains" 9))
    (assert-equals "IndexOf" 2 (gs/invoke lst "IndexOf" 3)))
  (let [dict (gs/new-dictionary :string :int {"a" 1 "b" 2})]
    (gs/invoke dict "Add" "c" 3)
    (assert-equals "count of the dictionary" 3 (.getCount ^Dictionary_2 dict))
    (assert-equals "ContainsKey" true (gs/invoke dict "ContainsKey" "a"))
    (assert-equals "ContainsKey of a key that is not in" false (gs/invoke dict "ContainsKey" "z"))))

;; ->net and ->clj: the value goes to the wrapper and comes back.
(defn- test-conversions-round-trip []
  (doseq [[t v] [[:int 42] [:long 5000000000] [:short 7] [:byte 200] [:double 1.5] [:single 1.5]
                 [:float 2.5] [:boolean true] [:char \a] [:string "abc"]]]
    (assert-equals (str "round trip of " t) v (gs/->clj (gs/->net t v))))
  (assert-equals "->clj of a value that is not a wrapper" "plain" (gs/->clj "plain"))
  (let [w (gs/->net :int 1)]
    (assert-equals "->net of a value already reflected" true (identical? w (gs/->net :int w)))))

;; The wrapper classes keep working as before, and also accept native values for the elements.
(defn- test-wrapper-classes-still-work []
  (let [lst (gs/new-list system.Int32 [(gs/->net :int 1)])]
    (gs/invoke lst "Add" 5)
    (assert-equals "list of the wrapper class" 2 (.getCount ^List_1 lst))))

(defn- test-wrong-values-are-reported []
  (assert-illegal-argument "An unknown native type" #(gs/new-list :nope))
  (assert-illegal-argument "A string for :int" #(gs/new-list :int ["x"]))
  (assert-illegal-argument "A decimal for :int" #(gs/new-list :int [1.5]))
  (assert-illegal-argument "A value out of range for :byte" #(gs/new-list :byte [300]))
  (assert-illegal-argument "A value out of range for :int" #(gs/new-list :int [5000000000]))
  (assert-illegal-argument "A value out of range for :short" #(gs/new-list :short [70000]))
  (assert-illegal-argument "A value out of range for an int parameter" #(gs/invoke (gs/new-list :int) "Insert" 5000000000 1))
  (assert-illegal-argument "->net of a type that is not native" #(gs/->net system.Object 1))
  (assert-illegal-argument "->net of the wrong value" #(gs/->net :int "x")))

(defn -main [& args]
  (netclj/init args)
  (try
    (test-keywords-as-type-arguments)
    (test-java-classes-as-type-arguments)
    (test-the-signature-has-the-wrapper)
    (test-invoke-converts-native-arguments)
    (test-conversions-round-trip)
    (test-wrapper-classes-still-work)
    (test-wrong-values-are-reported)
    (Console/WriteLine "Exiting with success")
    (Environment/Exit 0)
    (catch Throwable tre
      (.printStackTrace tre)
      (System/exit -1))))
