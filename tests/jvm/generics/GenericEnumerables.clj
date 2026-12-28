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

(ns generics.GenericEnumerables
  "Typed iteration of the .NET enumerables, and Java collections seen by .NET as enumerables."
  (:gen-class)
  (:require [netclj.GenericSupport :as gs]
            [netclj.NetClj :as netclj])
  (:import [system Console Environment Int32]
           [system.collections.generic List_1]
           [system.linq Enumerable]))

(defn- assert-equals [what expected actual]
  (when-not (= expected actual)
    (throw (AssertionError. (str what ": expected " expected ", was " actual)))))

(defn- int-list [& ns]
  (gs/new-list :int ns))

;; counts with the iterator itself, with one hasNext for each next
(defn- count-items [^Iterable items]
  (let [iterator (.iterator items)]
    (loop [n 0]
      (if (.hasNext iterator)
        (do (.next iterator) (recur (inc n)))
        n))))

;; asIterable gives the typed elements; the LINQ result is iterated from Java too.
(defn- test-typed-iteration []
  (let [lst     (int-list 1 2 3)
        numbers (gs/as-enumerable lst)
        total   (reduce (fn [sum ^Int32 item] (+ sum (.getValue item))) 0 (gs/invoke numbers "asIterable"))
        all     (gs/invoke-static Enumerable "Concat" numbers numbers)]
    (assert-equals "typed iteration" 6 total)
    (assert-equals "typed iteration of a LINQ result" 6 (count-items (gs/invoke all "asIterable")))
    (assert-equals "untyped iteration of a LINQ result" 6 (count-items all))
    (assert-equals "a LINQ result as a sequence" 6 (count (seq all)))))

;; Java collections seen by .NET as IEnumerable<T>: AddRange enumerates them, also more than once.
(defn- test-java-source []
  (let [lst    (int-list)
        source (gs/enumerable :int [1 2])]
    (gs/invoke lst "AddRange" source)
    (gs/invoke lst "AddRange" source)
    (assert-equals "AddRange" 4 (.getCount ^List_1 lst))
    (assert-equals "first index of 2" 1 (gs/invoke lst "IndexOf" 2)))
  (let [names (gs/new-list :string)]
    (gs/invoke names "AddRange" (gs/enumerable :string ["abc"]))
    (assert-equals "string element" true (gs/invoke names "Contains" "abc"))))

;; changes the list at each element: true if the loop fails instead of ending
(defn- fails-on-change? [^Iterable items lst]
  (let [iterator (.iterator items)]
    (try
      (while (.hasNext iterator)
        (.next iterator)
        (gs/invoke lst "Add" 3))
      false
      (catch RuntimeException _ true))))

;; a failure of the .NET enumerator must not look like the end of the elements
(defn- test-enumeration-failure []
  (let [lst     (int-list 1 2)
        numbers (gs/as-enumerable lst)]
    (assert-equals "typed loop: the change of the list is reported" true
                   (fails-on-change? (gs/invoke numbers "asIterable") lst))
    (assert-equals "untyped loop: the change of the list is reported" true
                   (fails-on-change? numbers lst))))

;; an exception of the Java source reaches the caller of the .NET code that enumerates it
(defn- test-java-failure []
  (let [failing  (reify Iterable
                   (iterator [_] (throw (IllegalStateException. "thrown by the Java source"))))
        lst      (int-list)
        source   (gs/enumerable system.Int32 failing)
        received (try
                   (gs/invoke lst "AddRange" source)
                   false
                   (catch Exception expected
                     (when-not (.contains (str (.getMessage expected)) "thrown by the Java source")
                       (throw expected))
                     true))]
    (assert-equals "the Java exception reaches the caller" true received)))

(defn -main [& args]
  (netclj/init args)
  (try
    (test-typed-iteration)
    (test-java-source)
    (test-enumeration-failure)
    (test-java-failure)
    (Console/WriteLine "Exiting with success")
    (Environment/Exit 0)
    (catch Throwable tre
      (.printStackTrace tre)
      (System/exit -1))))
