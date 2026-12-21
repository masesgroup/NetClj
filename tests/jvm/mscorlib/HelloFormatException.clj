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

(ns mscorlib.HelloFormatException
  (:gen-class)
  (:require [netclj.NetClj :as netclj])
  (:import [system Console Environment FormatException Int32]))

;; The runtime raises a .NET exception (a first-chance one for the CLR) and JCOReflector has to report it on
;; the Java side as the mapped exception type: no handler is registered on AppDomain.FirstChanceException here,
;; this is the plain path. Int32.Parse of a malformed string must throw a FormatException, which has to be
;; catchable more than once (a crash or a missing exception is a failure).
(defn- parse-must-throw-format-exception [text]
  (let [caught (atom nil)]
    (try
      (Int32/Parse text)
      (catch FormatException e
        (reset! caught e)))
    (when-not @caught
      (throw (AssertionError. (str "Int32.Parse(\"" text "\") did not throw a FormatException"))))
    (when-not (instance? FormatException @caught)
      (throw (AssertionError. (str "Expected a FormatException, got " (class @caught)))))))

(defn- test-format-exception-is-caught []
  ;; a valid string must not throw, so the catch above is really about the failure
  (when-not (= 42 (Int32/Parse "42"))
    (throw (AssertionError. "Int32.Parse(\"42\") returned a wrong value")))
  ;; the same failure many times: the exception path must be stable
  (dotimes [_ 100]
    (parse-must-throw-format-exception "not a number"))
  (parse-must-throw-format-exception "")
  (parse-must-throw-format-exception "12x"))

(defn -main [& args]
  (netclj/init args)
  (try
    (test-format-exception-is-caught)
    (Console/WriteLine "Exiting with success")
    (Environment/Exit 0)
    (catch Throwable tre
      (.printStackTrace tre)
      (System/exit -1))))
