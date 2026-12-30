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

(ns generics.GenericTasks
  "The .NET tasks seen from Clojure: await, and the Java futures as tasks."
  (:gen-class)
  (:require [netclj.GenericSupport :as gs]
            [netclj.NetClj :as netclj])
  (:import [java.util.concurrent CancellationException CompletableFuture CountDownLatch ExecutionException
                                 TimeUnit TimeoutException]
           [system Action_1 Console Environment]
           [system.threading.tasks Task]))

(defn- assert-equals [what expected actual]
  (when-not (= expected actual)
    (throw (AssertionError. (str what ": expected " expected ", was " actual)))))

(defn- delay-task [ms]
  (gs/invoke-static Task "Delay" ms))

;; The result of Task<T> is a native value when T is native; a task without a result gives nil.
(defn- test-await-gives-the-result []
  (assert-equals "Task<Int32>" 5 (gs/await (gs/invoke-static Task "FromResult" (gs/->net :int 5))))
  (assert-equals "Task<String>" "abc" (gs/await (gs/invoke-static Task "FromResult" (gs/->net :string "abc"))))
  (assert-equals "Task without a result" nil (gs/await (delay-task 100))))

(defn- test-await-with-a-timeout []
  (let [received (try
                   (gs/await (delay-task 5000) 100)
                   false
                   (catch TimeoutException _ true))]
    (assert-equals "the timeout is a TimeoutException" true received)))

;; A Java future that fails makes a faulted task; await throws the cause, not the ExecutionException.
(defn- test-failure-of-the-task []
  (let [pending (CompletableFuture.)
        task    (gs/->task pending)
        _       (.completeExceptionally pending (IllegalStateException. "failed in Java"))
        thrown  (try
                  (gs/await task)
                  nil
                  (catch Exception e e))]
    (when (nil? thrown)
      (throw (AssertionError. "The failure of the task must be thrown")))
    (assert-equals "the exception is not the wrapper" false (instance? ExecutionException thrown))
    (assert-equals "the message of the failure" true (.contains (str (.getMessage thrown)) "failed in Java"))))

(defn- test-cancellation-of-the-task []
  (let [abandoned (CompletableFuture.)
        task      (gs/->task abandoned)
        _         (.cancel abandoned false)
        received  (try
                    (gs/await task)
                    false
                    (catch CancellationException _ true))]
    (assert-equals "the cancellation is a CancellationException" true received)))

;; A Java future as a Task<T>: native values with a native type.
(defn- test-future-as-a-task []
  (assert-equals "completed future of :int" 42
                 (gs/await (gs/->task (CompletableFuture/completedFuture 42) :int)))
  (assert-equals "Clojure future of :int" 7 (gs/await (gs/->task (future 7) :int)))
  (assert-equals "future of :string" "abc"
                 (gs/await (gs/->task (CompletableFuture/completedFuture "abc") :string))))

;; The tasks are not lost by a garbage collection while .NET is still running them.
(defn- test-concurrent-tasks []
  (let [tasks (mapv #(delay-task (+ 100 %)) (range 50))]
    (System/gc)
    (doseq [task tasks]
      (gs/await task 60000))))

;; A continuation implemented in Clojure is called by .NET from its thread pool.
(defn- test-continuation []
  (let [latch        (CountDownLatch. 1)
        caller       (Thread/currentThread)
        on-thread    (atom nil)
        continuation (gs/delegate Action_1 [Task]
                                  (fn [antecedent]
                                    (reset! on-thread (Thread/currentThread))
                                    (.countDown latch)))
        task         (delay-task 50)]
    (gs/invoke task "ContinueWith" continuation)
    (assert-equals "the continuation is called" true (.await latch 10 TimeUnit/SECONDS))
    (assert-equals "on another thread" true (not (identical? caller @on-thread)))))

;; all the tests run, and the ones that fail are listed at the end: the first failure does not hide the others
(defn -main [& args]
  (netclj/init args)
  (try
    (let [tests    [["await-gives-the-result" test-await-gives-the-result]
                    ["await-with-a-timeout" test-await-with-a-timeout]
                    ["failure-of-the-task" test-failure-of-the-task]
                    ["cancellation-of-the-task" test-cancellation-of-the-task]
                    ["future-as-a-task" test-future-as-a-task]
                    ["concurrent-tasks" test-concurrent-tasks]
                    ["continuation" test-continuation]]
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
