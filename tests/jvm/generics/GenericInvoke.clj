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

(ns generics.GenericInvoke
  (:gen-class)
  (:require [netclj.GenericSupport :as gs]
            [netclj.NetClj :as netclj])
  (:import [java.util.concurrent.atomic AtomicInteger]
           [system Comparison_1 Console Environment UInt32]
           [system.collections.generic List_1]))

(defn- assert-equals [what expected actual]
  (when-not (= expected actual)
    (throw (AssertionError. (str what ": expected " expected ", was " actual)))))

(defn- assert-illegal-argument [what thunk]
  (try
    (thunk)
    (throw (AssertionError. (str what " must throw IllegalArgumentException")))
    (catch IllegalArgumentException _ nil)))

;; The case that needs a hint with the plain interop: the argument is not a local, so the compiler
;; binds the call to the explicit-interface Add(...) and the .NET side throws.
(defn- test-add-without-type-hints []
  (let [lst (gs/new-list system.Object)]
    (gs/invoke lst "Add" (system.Object.))
    (gs/invoke lst "Add" (system.Object.))
    (assert-equals "count after Add" 2 (.getCount ^List_1 lst))))

;; The overloads of different arity and the Clojure numbers for the int parameters.
(defn- test-insert-with-a-clojure-number []
  (let [lst (gs/new-list system.Object [(system.Object.)])]
    (gs/invoke lst "Insert" 0 (system.Object.))
    (assert-equals "count after Insert" 2 (.getCount ^List_1 lst))
    (gs/invoke lst "RemoveAt" 1)
    (assert-equals "count after RemoveAt" 1 (.getCount ^List_1 lst))))

;; Sort(Comparison_1) and Sort(IComparer_1) have the same arity: the class of the argument decides,
;; with no reflection by hand.
(defn- test-sort-with-a-delegate []
  (let [lst (gs/new-list system.Object [(system.Object.) (system.Object.)])
        calls (AtomicInteger.)
        ^Comparison_1 comparison (gs/delegate Comparison_1 [system.Object]
                                              (fn [_ _]
                                                (.incrementAndGet calls)
                                                0))]
    (gs/invoke lst "Sort" comparison)
    (when (zero? (.get calls))
      (throw (AssertionError. "The comparison delegate was never invoked")))))

(defn- test-static-method []
  (let [^UInt32 parsed (gs/invoke-static UInt32 "Parse" "7")]
    (assert-equals "parsed value" 0 (.CompareTo parsed ^UInt32 (UInt32/Parse "7")))))

(defn- test-the-same-call-twice []
  (let [lst (gs/new-list system.Object)]
    (dotimes [_ 3]
      (gs/invoke lst "Add" (system.Object.)))
    (assert-equals "count after three Add" 3 (.getCount ^List_1 lst))))

;; nil matches any reference type: Add and Contains have also an explicit-interface overload that
;; accepts it, but the one declared with the type variable wins, so the null reaches the .NET list.
(defn- test-nil-argument []
  (let [lst (gs/new-list system.Object)]
    (assert-equals "Contains(null) on an empty list" false (gs/invoke lst "Contains" nil))
    (gs/invoke lst "Add" nil)
    (assert-equals "count after Add(null)" 1 (.getCount ^List_1 lst))
    (assert-equals "Contains(null) after Add(null)" true (gs/invoke lst "Contains" nil))))

;; nil does not choose between overloads that are equally specific: Sort(Comparison_1) and
;; Sort(IComparer_1) are both applicable, so the call is an error that lists them. The method is
;; never called.
(defn- test-nil-with-equally-specific-overloads []
  (let [lst (gs/new-list system.Object)]
    (assert-illegal-argument "nil for Sort(Comparison_1) or Sort(IComparer_1)"
                             #(gs/invoke lst "Sort" nil))))

(defn- test-wrong-calls-are-reported []
  (let [lst (gs/new-list system.Object)]
    (assert-illegal-argument "An unknown method" #(gs/invoke lst "NoSuchMethod"))
    (assert-illegal-argument "An argument that is not a reflected object" #(gs/invoke lst "Add" 1))
    (assert-illegal-argument "A call on nil" #(gs/invoke nil "Add" (system.Object.)))))

(defn -main [& args]
  (netclj/init args)
  (try
    (test-add-without-type-hints)
    (test-insert-with-a-clojure-number)
    (test-sort-with-a-delegate)
    (test-static-method)
    (test-the-same-call-twice)
    (test-nil-argument)
    (test-nil-with-equally-specific-overloads)
    (test-wrong-calls-are-reported)
    (Console/WriteLine "Exiting with success")
    (Environment/Exit 0)
    (catch Throwable tre
      (.printStackTrace tre)
      (System/exit -1))))
