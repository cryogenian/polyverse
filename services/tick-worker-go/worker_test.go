package main

import (
	"context"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"reflect"
	"sync"
	"testing"
	"time"
)

func TestCalculateGrain(t *testing.T) {
	grain, err := calculateGrain(context.Background(), []int{5, 5, 7})
	if err != nil || grain != 17 {
		t.Fatalf("calculateGrain returned %d, %v", grain, err)
	}
}

func TestProcessRetriesSameResult(t *testing.T) {
	type submission struct {
		token string
		grain int64
	}
	requests := make(chan submission, 2)
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		var body struct{ GrainProduced int64 }
		if err := json.NewDecoder(r.Body).Decode(&body); err != nil {
			http.Error(w, err.Error(), http.StatusBadRequest)
			return
		}
		if r.Method != http.MethodPut || r.URL.Path != "/internal/tick-jobs/job-id/result" {
			http.NotFound(w, r)
			return
		}
		requests <- submission{r.Header.Get("X-Lease-Token"), body.GrainProduced}
		if len(requests) == 1 {
			w.WriteHeader(http.StatusServiceUnavailable)
			return
		}
		w.WriteHeader(http.StatusOK)
	}))
	defer server.Close()

	w := worker{api: worldAPI{baseURL: server.URL, client: server.Client()}}
	job := tickJob{ID: "job-id", LeaseToken: "lease-token", FarmRates: []int{5, 5}, LeaseDurationMs: 10000}
	ctx, cancel := context.WithTimeout(context.Background(), 3*time.Second)
	defer cancel()
	if err := w.process(ctx, job); err != nil {
		t.Fatal(err)
	}
	close(requests)
	var actual []submission
	for request := range requests {
		actual = append(actual, request)
	}
	expected := []submission{{"lease-token", 10}, {"lease-token", 10}}
	if !reflect.DeepEqual(actual, expected) {
		t.Fatalf("submissions = %v, want %v", actual, expected)
	}
}

func TestProcessRenewsLeaseWhileSubmitting(t *testing.T) {
	heartbeat := make(chan struct{})
	var renewed sync.Once
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Header.Get("X-Lease-Token") != "lease-token" {
			w.WriteHeader(http.StatusConflict)
			return
		}
		switch r.URL.Path {
		case "/internal/tick-jobs/job-id/heartbeat":
			renewed.Do(func() { close(heartbeat) })
			w.WriteHeader(http.StatusOK)
		case "/internal/tick-jobs/job-id/result":
			select {
			case <-heartbeat:
				w.WriteHeader(http.StatusOK)
			case <-r.Context().Done():
			}
		default:
			http.NotFound(w, r)
		}
	}))
	defer server.Close()

	w := worker{api: worldAPI{baseURL: server.URL, client: server.Client()}}
	job := tickJob{ID: "job-id", LeaseToken: "lease-token", FarmRates: []int{5}, LeaseDurationMs: 2000}
	ctx, cancel := context.WithTimeout(context.Background(), 3*time.Second)
	defer cancel()
	if err := w.process(ctx, job); err != nil {
		t.Fatal(err)
	}
}
