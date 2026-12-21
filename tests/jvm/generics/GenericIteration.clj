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

(ns generics.GenericIteration
  (:gen-class)
  (:require [netclj.GenericSupport :as gs]
            [netclj.NetClj :as netclj])
  (:import [system Console Environment]))

(defn- assert-equals [what expected actual]
  (when-not (= expected actual)
    (throw (AssertionError. (str what ": expected " expected ", was " actual)))))

(defn- new-objects [n]
  (repeatedly n #(system.Object.)))

;; The generated classes of the enumerable .NET types are java.lang.Iterable: the Clojure functions on
;; the sequences work on them with no helper. Only the number of the elements is checked here, because
;; the order of a hash set or of a dictionary is not specified.
(defn- test-empty-collections []
  (assert-equals "empty list" nil (seq (gs/new-list system.Object)))
  (assert-equals "empty list into a vector" [] (into [] (gs/new-list system.Object)))
  (assert-equals "empty hash set" nil (seq (gs/new-hash-set system.Object)))
  (assert-equals "empty dictionary" nil (seq (gs/new-dictionary system.Object system.Object))))

(defn- test-list-as-a-sequence []
  (let [lst (gs/new-list system.Object (new-objects 3))]
    (assert-equals "count of seq" 3 (count (seq lst)))
    (assert-equals "into a vector" 3 (count (into [] lst)))
    (assert-equals "map" 3 (count (map identity lst)))
    (assert-equals "reduce" 3 (reduce (fn [n _] (inc n)) 0 lst))
    (let [n (atom 0)]
      (doseq [_ lst] (swap! n inc))
      (assert-equals "doseq" 3 @n))))

(defn- test-iteration-can-be-repeated []
  (let [lst (gs/new-list system.Object (new-objects 2))]
    (assert-equals "first iteration" 2 (count (seq lst)))
    (assert-equals "second iteration" 2 (count (seq lst)))))

(defn- test-hash-set-as-a-sequence []
  (let [hs (gs/new-hash-set system.Object (new-objects 2))]
    (assert-equals "hash set" 2 (count (seq hs)))))

;; One element for each entry of the dictionary.
(defn- test-dictionary-as-a-sequence []
  (let [dict (gs/new-dictionary system.Object system.Object
                                (map vector (new-objects 2) (new-objects 2)))]
    (assert-equals "dictionary" 2 (count (seq dict)))
    (assert-equals "dictionary into a vector" 2 (count (into [] dict)))))

(defn -main [& args]
  (netclj/init args)
  (try
    (test-empty-collections)
    (test-list-as-a-sequence)
    (test-iteration-can-be-repeated)
    (test-hash-set-as-a-sequence)
    (test-dictionary-as-a-sequence)
    (Console/WriteLine "Exiting with success")
    (Environment/Exit 0)
    (catch Throwable tre
      (.printStackTrace tre)
      (System/exit -1))))
