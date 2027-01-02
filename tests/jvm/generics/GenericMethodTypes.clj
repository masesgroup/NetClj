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

(ns generics.GenericMethodTypes
  "The generic methods whose type arguments are given: invoke-generic."
  (:gen-class)
  (:require [netclj.GenericSupport :as gs]
            [netclj.NetClj :as netclj])
  (:import [org.mases.jcobridge.netreflection JCOBridgeInstance NetException]
           [system Console Environment]
           [system.collections.generic IEnumerable_1Implementation]
           [system.linq Enumerable]
           [system.threading.tasks Task Task_1]))

(defn- assert-equals [what expected actual]
  (when-not (= expected actual)
    (throw (AssertionError. (str what ": expected " expected ", was " actual)))))

(defn- assert-illegal-argument [what thunk]
  (try
    (thunk)
    (throw (AssertionError. (str what " must throw IllegalArgumentException")))
    (catch IllegalArgumentException _ nil)))

;; T of Enumerable.Empty<T>() is not in the arguments.
(defn- test-empty-of-a-type []
  (let [empty (gs/invoke-generic Enumerable "Empty" [:int] IEnumerable_1Implementation)]
    (assert-equals "Count of Empty<Int32>" 0 (gs/invoke-static Enumerable "Count" empty))))

;; TResult of OfType<TResult>(IEnumerable) is not in the arguments: the elements of that type are kept.
(defn- test-of-type []
  (let [mixed (gs/new-list system.Object [(gs/->net :int 1) (system.Object.) (gs/->net :int 2)])
        ints  (gs/invoke-generic Enumerable "OfType" [:int] IEnumerable_1Implementation mixed)]
    (assert-equals "Count of OfType<Int32>" 2 (gs/invoke-static Enumerable "Count" ints))))

;; Task.FromException<Int32>: a faulted Task<Int32>. The .NET exception is an object of the bridge wrapped in
;; a NetException, a reflected argument: system.InvalidOperationException is the Java exception that a .NET
;; error becomes, and has no .NET object behind.
(defn- test-from-exception-of-a-type []
  (let [exception (.NewObject (.GetType (JCOBridgeInstance/getInstance "mscorlib")
                                        "System.InvalidOperationException, mscorlib")
                              (object-array ["failed in .NET"]))
        task      (gs/invoke-generic Task "FromException" [:int] Task_1 (NetException. ^Object exception))
        thrown    (try
                    (gs/await task 30000)
                    nil
                    (catch Exception e e))]
    (when (nil? thrown)
      (throw (AssertionError. "The task must be faulted")))
    (assert-equals "the failure is the one of the exception" true
                   (.contains (str (.getMessage thrown)) "failed in .NET"))))

(defn- test-wrong-usage-is-reported []
  (assert-illegal-argument "A type argument that is not a type" #(gs/invoke-generic Enumerable "Empty" [:nope] nil))
  (assert-illegal-argument "A class that is not reflected" #(gs/invoke-generic String "Empty" [:int] nil)))

(defn -main [& args]
  (netclj/init args)
  (try
    (let [tests    [["empty-of-a-type" test-empty-of-a-type]
                    ["of-type" test-of-type]
                    ["from-exception-of-a-type" test-from-exception-of-a-type]
                    ["wrong-usage" test-wrong-usage-is-reported]]
          failures (vec (keep (fn [[test-name f]]
                                (try
                                  (f)
                                  nil
                                  (catch Throwable t
                                    (println (str "FAILED " test-name ": " t))
                                    (.printStackTrace t)
                                    test-name)))
                              tests))]
      (if (seq failures)
        (do (println (str "Failed tests: " failures))
            (System/exit -1))
        (do (Console/WriteLine "Exiting with success")
            (Environment/Exit 0))))
    (catch Throwable tre
      (.printStackTrace tre)
      (System/exit -1))))
