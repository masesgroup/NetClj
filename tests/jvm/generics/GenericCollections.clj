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

(ns generics.GenericCollections
  (:gen-class)
  (:require [netclj.GenericSupport :as gs]
            [netclj.NetClj :as netclj])
  (:import [system Console Environment UInt32]
           [system.collections.generic Dictionary_2 HashSet_1 List_1]))

(defn- assert-equals [what expected actual]
  (when-not (= expected actual)
    (throw (AssertionError. (str what ": expected " expected ", was " actual)))))

(defn- test-empty-collections []
  (assert-equals "empty list" 0 (.getCount ^List_1 (gs/new-list system.Object)))
  (assert-equals "empty hash set" 0 (.getCount ^HashSet_1 (gs/new-hash-set system.Object)))
  (assert-equals "empty dictionary" 0
                 (.getCount ^Dictionary_2 (gs/new-dictionary system.Object system.Object))))

;; The initial elements are added with the generic Add(T): Clojure alone would bind the call to the
;; explicit-interface Add(...), which throws UnsupportedOperationException.
(defn- test-list-with-initial-elements []
  (let [^List_1 lst (gs/new-list system.Object [(system.Object.) (system.Object.)])]
    (assert-equals "list of objects" 2 (.getCount lst)))
  (let [^List_1 lst (gs/new-list system.UInt32 [(UInt32/Parse "1") (UInt32/Parse "2") (UInt32/Parse "3")])]
    (assert-equals "list of UInt32" 3 (.getCount lst))))

(defn- test-hash-set-with-initial-elements []
  (let [^HashSet_1 hs (gs/new-hash-set system.Object [(system.Object.) (system.Object.)])]
    (assert-equals "hash set" 2 (.getCount hs))))

(defn- test-dictionary-with-initial-entries []
  (let [^Dictionary_2 dict (gs/new-dictionary system.Object system.Object
                                              [[(system.Object.) (system.Object.)]
                                               [(system.Object.) (system.Object.)]])]
    (assert-equals "dictionary" 2 (.getCount dict))))

(defn- test-wrong-element-type-is-reported []
  (try
    (gs/new-list system.Object [1 2])
    (throw (AssertionError. "An element that is not a reflected object must be rejected"))
    (catch IllegalArgumentException _ nil)))

(defn -main [& args]
  (netclj/init args)
  (try
    (test-empty-collections)
    (test-list-with-initial-elements)
    (test-hash-set-with-initial-elements)
    (test-dictionary-with-initial-entries)
    (test-wrong-element-type-is-reported)
    (Console/WriteLine "Exiting with success")
    (Environment/Exit 0)
    (catch Throwable tre
      (.printStackTrace tre)
      (System/exit -1))))
