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

(ns generics.GenericLinq
  (:gen-class)
  (:require [netclj.GenericSupport :as gs]
            [netclj.NetClj :as netclj])
  (:import [system Console Environment Func_2 Func_3 UInt32]
           [system.collections.generic IEnumerable_1Implementation List_1]
           [system.linq Enumerable]))

(defn- assert-equals [what expected actual]
  (when-not (= expected actual)
    (throw (AssertionError. (str what ": expected " expected ", was " actual)))))

(defn- assert-illegal-argument [what thunk]
  (try
    (thunk)
    (throw (AssertionError. (str what " must throw IllegalArgumentException")))
    (catch IllegalArgumentException _ nil)))

(defn- uint [n]
  (gs/invoke-static UInt32 "Parse" (str n)))

;; List_1 extends NetObjectEnumerable and does not implement IEnumerable_1, which is what the methods of
;; Enumerable take: IEnumerable_1Implementation gives the interface of the same .NET object.
(defn- numbers [& ns]
  (let [lst (gs/new-list system.UInt32 (map uint ns))]
    (IEnumerable_1Implementation. (.getJCOInstance ^List_1 lst))))

;; The queries are evaluated by the .NET side (Count, ToList): the result is not iterated from Java.
(defn- linq-count [source]
  (gs/invoke-static Enumerable "Count" source))

(defn- list-count [source]
  (.getCount ^List_1 (gs/invoke-static Enumerable "ToList" source)))

;; The result of Func<T,TResult> is declared with the type variable TResult: the Invoke generated for the
;; delegate returns the wrapper of the .NET value, and a Clojure boolean cannot take its place.
(defn- boolean-wrapper [b]
  (gs/invoke-static system.Boolean "valueOf" b))

(defn- greater-than
  "Func<UInt32, bool>: true for the elements greater than limit."
  [limit]
  (let [^UInt32 bound (uint limit)]
    (gs/delegate Func_2 [system.UInt32 system.Boolean]
                 (fn [x] (boolean-wrapper (pos? (.CompareTo ^UInt32 x bound)))))))

(defn- test-the-source-is-enumerated []
  (assert-equals "Count of the source" 5 (linq-count (numbers 1 2 3 4 5))))

(defn- test-where-with-a-predicate []
  (let [result (gs/invoke-static Enumerable "Where" (numbers 1 2 3 4 5) (greater-than 2))]
    (assert-equals "Count of Where" 3 (linq-count result))
    (assert-equals "ToList of Where" 3 (list-count result))))

(defn- test-select-projects-each-element []
  (let [seven (uint 7)
        project (gs/delegate Func_2 [system.UInt32 system.UInt32] (fn [_] seven))
        result (gs/invoke-static Enumerable "Select" (numbers 1 2 3 4 5) project)]
    (assert-equals "Count of Select" 5 (linq-count result))))

(defn- test-where-then-select []
  (let [filtered (gs/invoke-static Enumerable "Where" (numbers 1 2 3 4 5) (greater-than 3))
        same (gs/delegate Func_2 [system.UInt32 system.UInt32] identity)
        projected (gs/invoke-static Enumerable "Select" filtered same)]
    (assert-equals "Count after Where and Select" 2 (linq-count projected))))

;; Where(Func_2) and Where(Func_3) have the same arity: the class of the delegate decides.
(defn- test-where-with-the-index []
  (let [first-two (gs/delegate Func_3 [system.UInt32 system.Int32 system.Boolean]
                               (fn [_ i] (boolean-wrapper (< (Long/parseLong (str i)) 2))))
        result (gs/invoke-static Enumerable "Where" (numbers 5 6 7 8) first-two)]
    (assert-equals "Count of Where with the index" 2 (linq-count result))))

;; nil matches both Where(Func_2) and Where(Func_3), which are equally specific: it is an error.
(defn- test-nil-predicate-is-ambiguous []
  (assert-illegal-argument "nil for Func_2 or Func_3"
                           #(gs/invoke-static Enumerable "Where" (numbers 1) nil)))

(defn -main [& args]
  (netclj/init args)
  (try
    (test-the-source-is-enumerated)
    (test-where-with-a-predicate)
    (test-select-projects-each-element)
    (test-where-then-select)
    (test-where-with-the-index)
    (test-nil-predicate-is-ambiguous)
    (Console/WriteLine "Exiting with success")
    (Environment/Exit 0)
    (catch Throwable tre
      (.printStackTrace tre)
      (System/exit -1))))
