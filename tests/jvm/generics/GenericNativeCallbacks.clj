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

(ns generics.GenericNativeCallbacks
  (:gen-class)
  (:require [netclj.GenericSupport :as gs]
            [netclj.NetClj :as netclj])
  (:import [system Comparison_1 Console Environment Func_2 Int32 Predicate_1]
           [system.collections.generic Dictionary_2 IEqualityComparer_1]))

(defn- assert-equals [what expected actual]
  (when-not (= expected actual)
    (throw (AssertionError. (str what ": expected " expected ", was " actual)))))

;; The functions that .NET calls receive native values when the type argument is a native one. The
;; delegate is called directly here, so the arguments are the ones that the test passes.
(defn- test-arguments-are-native-with-a-native-type []
  (let [seen (atom nil)
        cmp (gs/delegate Comparison_1 [:int] (fn [x y] (reset! seen [(class x) (class y)]) 0))]
    (gs/invoke cmp "Invoke" (gs/->net :int 1) (gs/->net :int 2))
    (assert-equals "arguments of the delegate of :int" [Integer Integer] @seen)))

(defn- test-arguments-are-wrappers-with-a-wrapper-class []
  (let [seen (atom nil)
        cmp (gs/delegate Comparison_1 [system.Int32] (fn [x y] (reset! seen [(class x) (class y)]) 0))]
    (gs/invoke cmp "Invoke" (gs/->net :int 1) (gs/->net :int 2))
    (assert-equals "arguments of the delegate of system.Int32" [Int32 Int32] @seen)))

;; The result declared with a type variable (TResult of Func<T,TResult>) is converted to the wrapper.
(defn- test-result-is-converted-to-the-wrapper []
  (let [greater-than-one (gs/delegate Func_2 [:int :boolean] (fn [x] (> x 1)))
        raw (gs/invoke greater-than-one "Invoke" (gs/->net :int 2))]
    (assert-equals "class of the result" system.Boolean (class raw))
    (assert-equals "value of the result" true (gs/->clj raw))
    (assert-equals "false" false (gs/->clj (gs/invoke greater-than-one "Invoke" (gs/->net :int 1))))))

;; Through .NET: Sort calls back the Clojure function with native values.
(defn- test-delegate-sorts-a-list-of-native-values []
  (let [lst (gs/new-list :int [1 3 2])
        descending (gs/delegate Comparison_1 [:int] (fn [x y] (compare y x)))]
    (gs/invoke lst "Sort" descending)
    (assert-equals "3 is the first" 0 (gs/invoke lst "IndexOf" 3))
    (assert-equals "1 is the last" 2 (gs/invoke lst "IndexOf" 1))))

(defn- test-predicate-with-native-values []
  (let [lst (gs/new-list :int [1 2 3])
        greater (fn [limit] (gs/delegate Predicate_1 [:int] (fn [x] (> x limit))))]
    (assert-equals "Exists above 2" true (gs/invoke lst "Exists" (greater 2)))
    (assert-equals "Exists above 5" false (gs/invoke lst "Exists" (greater 5)))))

(defn- test-comparer-of-native-values []
  (let [lst (gs/new-list :int [1 3 2])]
    (with-open [descending (gs/comparer :int (fn [x y] (compare y x)))]
      (gs/invoke lst "Sort" descending))
    (assert-equals "3 is the first" 0 (gs/invoke lst "IndexOf" 3))))

(defn- test-equality-comparer-of-native-strings []
  (let [ignore-case (gs/equality-comparer :string
                                          (fn [x y] (.equalsIgnoreCase ^String x ^String y))
                                          (fn [v] (.hashCode (.toLowerCase ^String v java.util.Locale/ROOT))))
        dict (gs/new-generic-with Dictionary_2 [:string :int] [IEqualityComparer_1] [ignore-case])]
    (gs/invoke dict "Add" "abc" 1)
    (System/gc)
    (Thread/sleep 500)
    (System/gc)
    (assert-equals "ContainsKey ignoring the case" true (gs/invoke dict "ContainsKey" "ABC"))))

(defn -main [& args]
  (netclj/init args)
  (try
    (test-arguments-are-native-with-a-native-type)
    (test-arguments-are-wrappers-with-a-wrapper-class)
    (test-result-is-converted-to-the-wrapper)
    (test-delegate-sorts-a-list-of-native-values)
    (test-predicate-with-native-values)
    (test-comparer-of-native-values)
    (test-equality-comparer-of-native-strings)
    (Console/WriteLine "Exiting with success")
    (Environment/Exit 0)
    (catch Throwable tre
      (.printStackTrace tre)
      (System/exit -1))))
