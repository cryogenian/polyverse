package main

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
)

var errLeaseLost = errors.New("tick lease lost")

type tickJob struct {
	ID              string `json:"id"`
	WorldID         string `json:"worldId"`
	TickNumber      int64  `json:"tickNumber"`
	FarmRates       []int  `json:"farmRates"`
	LeaseToken      string `json:"leaseToken"`
	LeaseDurationMs int64  `json:"leaseDurationMs"`
}

type worldAPI struct {
	baseURL string
	client  *http.Client
}

type apiError struct {
	status int
}

func (e apiError) Error() string { return fmt.Sprintf("world API returned HTTP %d", e.status) }

func retryable(err error) bool {
	if errors.Is(err, errLeaseLost) {
		return false
	}
	var response apiError
	return !errors.As(err, &response) || response.status >= 500 || response.status == http.StatusTooManyRequests
}

func (api worldAPI) claim(ctx context.Context) (*tickJob, error) {
	var job tickJob
	status, err := api.request(ctx, http.MethodPost, "/claim?waitMs=15000", "", nil, &job)
	if err != nil || status == http.StatusNoContent {
		return nil, err
	}
	if status != http.StatusOK || job.ID == "" || job.LeaseToken == "" || job.LeaseDurationMs < 1000 {
		return nil, fmt.Errorf("invalid claim response (HTTP %d)", status)
	}
	return &job, nil
}

func (api worldAPI) heartbeat(ctx context.Context, job tickJob) error {
	_, err := api.request(ctx, http.MethodPost, "/"+job.ID+"/heartbeat", job.LeaseToken, nil, nil)
	return err
}

func (api worldAPI) submit(ctx context.Context, job tickJob, grain int64) error {
	body := struct {
		GrainProduced int64 `json:"grainProduced"`
	}{GrainProduced: grain}
	_, err := api.request(ctx, http.MethodPut, "/"+job.ID+"/result", job.LeaseToken, body, nil)
	return err
}

func (api worldAPI) request(ctx context.Context, method, path, token string, body any, out any) (int, error) {
	var payload []byte
	if body != nil {
		var err error
		payload, err = json.Marshal(body)
		if err != nil {
			return 0, err
		}
	}
	uri := api.baseURL + "/internal/tick-jobs" + path
	request, err := http.NewRequestWithContext(ctx, method, uri, bytes.NewReader(payload))
	if err != nil {
		return 0, err
	}
	if token != "" {
		request.Header.Set("X-Lease-Token", token)
	}
	if body != nil {
		request.Header.Set("Content-Type", "application/json")
	}
	response, err := api.client.Do(request)
	if err != nil {
		return 0, err
	}
	defer response.Body.Close()

	switch response.StatusCode {
	case http.StatusNotFound, http.StatusConflict:
		if token != "" {
			return response.StatusCode, errLeaseLost
		}
	case http.StatusOK:
		if out != nil {
			return response.StatusCode, json.NewDecoder(response.Body).Decode(out)
		}
		_, err = io.Copy(io.Discard, response.Body)
		return response.StatusCode, err
	case http.StatusNoContent:
		return response.StatusCode, nil
	}
	return response.StatusCode, apiError{status: response.StatusCode}
}
