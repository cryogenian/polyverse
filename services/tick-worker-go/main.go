package main

import (
	"context"
	"log"
	"net/http"
	"net/url"
	"os"
	"os/signal"
	"strings"
	"syscall"
	"time"
)

func main() {
	worldURL := strings.TrimRight(os.Getenv("WORLD_URL"), "/")
	parsed, err := url.Parse(worldURL)
	if err != nil || parsed.Host == "" || (parsed.Scheme != "http" && parsed.Scheme != "https") {
		log.Fatal("WORLD_URL must be an absolute HTTP URL")
	}
	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()

	api := worldAPI{baseURL: worldURL, client: &http.Client{Timeout: 18 * time.Second}}
	w := worker{api: api}
	w.run(ctx)
}
