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

(ns generics.GenericDelegateHelper
  (:gen-class)
  (:require [netclj.GenericSupport :as gs]
            [netclj.NetClj :as netclj])
  (:import [java.util.concurrent.atomic AtomicInteger]
           [org.mases.jcobridge.netreflection IJCOBridgeReflected]
           [system Action_1 Comparison_1 Console Environment Predicate_1]
           [system.collections.generic List_1]))

;; The element is bound to a local and the hint is put on the local: a hint on the constructor
;; call itself is ignored by the compiler (it already knows the class of a `new` expression), and
;; Clojure would pick the explicit-interface Add(...) that throws UnsupportedOperationException.
(defn- new-list-of-objects ^List_1 [n]
  (let [^List_1 lst (gs/new-generic List_1 [system.Object])]
    (dotimes [_ n]
      (let [o (system.Object.)]
        (.Add lst ^IJCOBridgeReflected o)))
    lst))

(defn- assert-illegal-argument [what thunk]
  (try
    (thunk)
    (throw (AssertionError. (str what " must throw IllegalArgumentException")))
    (catch IllegalArgumentException _ nil)))

;; void return: gs/delegate for Action<T>, invoked once for each element of the list.
(defn- test-action-delegate-is-invoked-for-each-element []
  (let [^List_1 lst (new-list-of-objects 3)
        calls (AtomicInteger.)
        ^Action_1 action (gs/delegate Action_1 [system.Object]
                                      (fn [_]
                                        (.incrementAndGet calls)
                                        nil))]
    (.ForEach lst action)
    (when-not (= 3 (.get calls))
      (throw (AssertionError. (str "Action must be invoked 3 times, was " (.get calls)))))))

;; boolean return: the value of the Clojure fn is the one seen by the .NET code.
(defn- test-predicate-delegate-returns-a-boolean []
  (let [^List_1 lst (new-list-of-objects 2)
        ^Predicate_1 always (gs/delegate Predicate_1 [system.Object] (fn [_] true))
        ^Predicate_1 never (gs/delegate Predicate_1 [system.Object] (fn [_] false))]
    (when-not (.Exists lst always)
      (throw (AssertionError. "Exists must be true when the predicate returns true")))
    (when (.Exists lst never)
      (throw (AssertionError. "Exists must be false when the predicate returns false")))))

;; The delegates of the same class and type arguments share the generated class.
(defn- test-delegates-of-the-same-type-share-the-class []
  (let [a (gs/delegate Predicate_1 [system.Object] (fn [_] true))
        b (gs/delegate Predicate_1 [system.Object] (fn [_] false))]
    (when-not (identical? (class a) (class b))
      (throw (AssertionError. "The generated class must be cached")))))

(defn- test-wrong-usage-is-reported []
  (assert-illegal-argument "A class without Invoke"
                           #(gs/delegate List_1 [system.Object] (fn [] nil)))
  (assert-illegal-argument "An implementation that is not a function"
                           #(gs/delegate Comparison_1 [system.Object] "not a function")))

(defn -main [& args]
  (netclj/init args)
  (try
    (test-action-delegate-is-invoked-for-each-element)
    (test-predicate-delegate-returns-a-boolean)
    (test-delegates-of-the-same-type-share-the-class)
    (test-wrong-usage-is-reported)
    (Console/WriteLine "Exiting with success")
    (Environment/Exit 0)
    (catch Throwable tre
      (.printStackTrace tre)
      (System/exit -1))))
