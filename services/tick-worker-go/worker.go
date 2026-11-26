package main

import (
	"context"
	"errors"
	"log"
	"net/http"
	"time"
)

type worker struct {
	api worldAPI
}

func (w worker) run(ctx context.Context) {
	for ctx.Err() == nil {
		job, err := w.api.claim(ctx)
		if err != nil {
			if ctx.Err() == nil {
				log.Printf("claim failed: %v", err)
				wait(ctx, time.Second)
			}
			continue
		}
		if job == nil {
			continue
		}
		if err := w.process(ctx, *job); err != nil && ctx.Err() == nil {
			log.Printf("world %s tick %d: %v", job.WorldID, job.TickNumber, err)
		}
	}
}

func (w worker) process(parent context.Context, job tickJob) error {
	ctx, cancel := context.WithCancelCause(parent)
	defer cancel(context.Canceled)
	go w.keepLease(ctx, cancel, job)

	grain, err := calculateGrain(ctx, job.FarmRates)
	if err != nil {
		return err
	}
	for ctx.Err() == nil {
		err = w.api.submit(ctx, job, grain)
		if err == nil {
			log.Printf("world %s completed tick %d, produced %d grain", job.WorldID, job.TickNumber, grain)
			return nil
		}
		if !shouldRetryLeaseRequest(err) {
			return err
		}
		wait(ctx, 250*time.Millisecond)
	}
	return context.Cause(ctx)
}

func (w worker) keepLease(ctx context.Context, cancel context.CancelCauseFunc, job tickJob) {
	duration := time.Duration(job.LeaseDurationMs) * time.Millisecond
	interval := duration / 3
	expiresAt := time.Now().Add(duration)
	for ctx.Err() == nil {
		remaining := time.Until(expiresAt)
		if remaining <= 0 {
			cancel(errLeaseLost)
			return
		}
		wait(ctx, min(interval, remaining))
		if ctx.Err() != nil {
			return
		}
		if time.Until(expiresAt) <= 0 {
			cancel(errLeaseLost)
			return
		}
		requestContext, finish := context.WithTimeout(ctx, interval)
		started := time.Now()
		err := w.api.heartbeat(requestContext, job)
		finish()
		if err == nil {
			expiresAt = started.Add(duration)
		} else if !shouldRetryLeaseRequest(err) {
			cancel(err)
			return
		}
	}
}

func calculateGrain(ctx context.Context, rates []int) (int64, error) {
	var grain int64
	for _, rate := range rates {
		if ctx.Err() != nil {
			return 0, context.Cause(ctx)
		}
		if rate <= 0 {
			return 0, errors.New("invalid farm production rate")
		}
		grain += int64(rate)
	}
	return grain, nil
}

func shouldRetryLeaseRequest(err error) bool {
	if errors.Is(err, errLeaseLost) {
		return false
	}
	var response apiError
	return !errors.As(err, &response) || response.status >= 500 || response.status == http.StatusTooManyRequests
}

func wait(ctx context.Context, duration time.Duration) {
	timer := time.NewTimer(duration)
	defer timer.Stop()
	select {
	case <-ctx.Done():
	case <-timer.C:
	}
}
