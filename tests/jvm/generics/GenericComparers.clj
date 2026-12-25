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

(ns generics.GenericComparers
  (:gen-class)
  (:require [netclj.GenericSupport :as gs]
            [netclj.NetClj :as netclj])
  (:import [java.util.concurrent.atomic AtomicInteger]
           [org.mases.jcobridge.netreflection NetString]
           [system Console Environment IDisposableImplementation IDisposableListener Int32]
           [system.collections.generic Dictionary_2 IEqualityComparer_1 List_1]))

(defn- assert-equals [what expected actual]
  (when-not (= expected actual)
    (throw (AssertionError. (str what ": expected " expected ", was " actual)))))

(defn- assert-illegal-argument [what thunk]
  (try
    (thunk)
    (throw (AssertionError. (str what " must throw IllegalArgumentException")))
    (catch IllegalArgumentException _ nil)))

(defn- int32 [n]
  (gs/invoke-static Int32 "valueOf" n))

;; IComparer<T> implemented by a Clojure fn and passed to Sort(IComparer_1): descending order.
(defn- test-comparer-sorts-a-list []
  (let [lst (gs/new-list system.Int32 [(int32 1) (int32 3) (int32 2)])]
    (with-open [descending (gs/comparer system.Int32
                                        (fn [x y] (compare (.getValue ^Int32 y) (.getValue ^Int32 x))))]
      (gs/invoke lst "Sort" descending))
    (assert-equals "3 is the first after the descending sort" 0 (gs/invoke lst "IndexOf" (int32 3)))
    (assert-equals "1 is the last after the descending sort" 2 (gs/invoke lst "IndexOf" (int32 1)))))

;; IEqualityComparer<T> passed to the constructor of the dictionary: keys are compared ignoring the case.
;; .NET keeps the comparer and uses it after a Java garbage collection.
(defn- test-equality-comparer-of-a-dictionary []
  (let [ignore-case (gs/equality-comparer NetString
                                          (fn [x y] (.equalsIgnoreCase (.getValue ^NetString x) (.getValue ^NetString y)))
                                          (fn [v] (.hashCode (.toLowerCase (.getValue ^NetString v) java.util.Locale/ROOT))))
        dict (gs/new-generic-with Dictionary_2 [NetString Int32] [IEqualityComparer_1] [ignore-case])]
    (gs/invoke dict "Add" (NetString/valueOf "abc") (int32 1))
    (System/gc)
    (Thread/sleep 500)
    (System/gc)
    (when-not (gs/invoke dict "ContainsKey" (NetString/valueOf "ABC"))
      (throw (AssertionError. "The Clojure comparer was not used")))))

;; IDisposable has no type arguments: the call goes through .NET.
(defn- test-disposable []
  (let [calls (AtomicInteger.)]
    (with-open [^IDisposableListener listener (gs/disposable (fn [] (.incrementAndGet calls) nil))]
      (.Dispose (IDisposableImplementation. (.getJCOInstance listener))))
    (assert-equals "calls of Dispose" 1 (.get calls))))

(defn- test-wrong-usage-is-reported []
  (assert-illegal-argument "A comparer that is not a function" #(gs/comparer system.Int32 "not a function"))
  (assert-illegal-argument "An equality comparer without the hash function"
                           #(gs/equality-comparer NetString (fn [x y] true) nil))
  (assert-illegal-argument "A disposable that is not a function" #(gs/disposable 42)))

(defn -main [& args]
  (netclj/init args)
  (try
    (test-comparer-sorts-a-list)
    (test-equality-comparer-of-a-dictionary)
    (test-disposable)
    (test-wrong-usage-is-reported)
    (Console/WriteLine "Exiting with success")
    (Environment/Exit 0)
    (catch Throwable tre
      (.printStackTrace tre)
      (System/exit -1))))
