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

(ns generics.GenericConstructorArguments
  (:gen-class)
  (:require [netclj.GenericSupport :as gs]
            [netclj.NetClj :as netclj])
  (:import [java.lang.reflect ParameterizedType]
           [system Console Environment]
           [system.collections.generic HashSet_1 IEnumerable_1 List_1]))

(defn- assert-equals [what expected actual]
  (when-not (= expected actual)
    (throw (AssertionError. (str what ": expected " expected ", was " actual)))))

(defn- assert-illegal-argument [what thunk]
  (try
    (thunk)
    (throw (AssertionError. (str what " must throw IllegalArgumentException")))
    (catch IllegalArgumentException _ nil)))

;; The constructors of List_1 and HashSet_1 take an IEnumerable_1, which the collections do not
;; implement directly: the static ToIEnumerable_1 gives the interface of the same .NET object.
(defn- enumerable-of [coll]
  (gs/invoke-static IEnumerable_1 "ToIEnumerable_1" coll))

(defn- test-list-from-another-collection []
  (let [source (gs/new-list system.Object [(system.Object.) (system.Object.) (system.Object.)])
        ^List_1 copy (gs/new-generic-with List_1 [system.Object] [IEnumerable_1] [(enumerable-of source)])]
    (assert-equals "elements of the copy" 3 (.getCount copy))
    (assert-equals "elements of the source" 3 (.getCount ^List_1 source))))

(defn- test-hash-set-from-another-collection []
  (let [source (gs/new-list system.Object [(system.Object.) (system.Object.)])
        ^HashSet_1 hs (gs/new-generic-with HashSet_1 [system.Object] [IEnumerable_1] [(enumerable-of source)])]
    (assert-equals "elements of the hash set" 2 (.getCount hs))))

;; The type arguments reach the generic signature of the generated class, which is what JCOBridge reads.
(defn- test-generic-signature-is-kept []
  (let [copy (gs/new-generic-with List_1 [system.Object] [IEnumerable_1]
                                  [(enumerable-of (gs/new-list system.Object))])
        ^ParameterizedType signature (.getGenericSuperclass (class copy))
        arguments (.getActualTypeArguments signature)]
    (assert-equals "raw type" List_1 (.getRawType signature))
    (assert-equals "type argument" system.Object (aget arguments 0))))

;; The constructor is part of the cache key: the class of a constructor with arguments is not the one of
;; the constructor without arguments.
(defn- test-the-constructor-is-part-of-the-cache []
  (let [plain (gs/new-generic List_1 [system.Object])
        with-args (gs/new-generic-with List_1 [system.Object] [IEnumerable_1] [(enumerable-of plain)])]
    (when (identical? (class plain) (class with-args))
      (throw (AssertionError. "Constructors with different parameters must generate different classes")))))

(defn- test-wrong-usage-is-reported []
  (assert-illegal-argument "A primitive constructor parameter"
                           #(gs/new-generic-with List_1 [system.Object] [Integer/TYPE] [(int 4)]))
  (assert-illegal-argument "A constructor that does not exist"
                           #(gs/new-generic-with List_1 [system.Object] [String] ["x"]))
  (assert-illegal-argument "A different number of types and arguments"
                           #(gs/new-generic-with List_1 [system.Object] [IEnumerable_1] [])))

(defn -main [& args]
  (netclj/init args)
  (try
    (test-list-from-another-collection)
    (test-hash-set-from-another-collection)
    (test-generic-signature-is-kept)
    (test-the-constructor-is-part-of-the-cache)
    (test-wrong-usage-is-reported)
    (Console/WriteLine "Exiting with success")
    (Environment/Exit 0)
    (catch Throwable tre
      (.printStackTrace tre)
      (System/exit -1))))
