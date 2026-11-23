use futures_util::{SinkExt, StreamExt};
use partlock_common::error::Result;
use partlock_common::protocol::{IncomingWsMessage, OutgoingWsMessage, WsRole};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;
use std::time::Duration;
use tokio::sync::broadcast;
use tokio_tungstenite::connect_async;
use tokio_tungstenite::tungstenite::Message;

#[derive(Clone, Debug)]
pub struct ControllerWsClient {
    running: Arc<AtomicBool>,
    event_tx: broadcast::Sender<IncomingWsMessage>,
}

pub type DomWsClient = ControllerWsClient;

impl Default for ControllerWsClient {
    fn default() -> Self {
        Self::new()
    }
}

impl ControllerWsClient {
    pub fn new() -> Self {
        let (event_tx, _) = broadcast::channel(100);
        Self {
            running: Arc::new(AtomicBool::new(false)),
            event_tx,
        }
    }

    /// Subscribe to incoming server WebSocket events.
    pub fn subscribe(&self) -> broadcast::Receiver<IncomingWsMessage> {
        self.event_tx.subscribe()
    }

    pub fn is_running(&self) -> bool {
        self.running.load(Ordering::SeqCst)
    }

    pub fn stop(&self) {
        self.running.store(false, Ordering::SeqCst);
    }

    /// Connects to server WebSocket and enters an event dispatch loop with auto-reconnection.
    pub async fn connect_and_listen(
        &self,
        server_url: String,
        device_id: Option<String>,
        auth_token: Option<String>,
    ) -> Result<()> {
        let ws_url = server_url
            .replace("http://", "ws://")
            .replace("https://", "wss://")
            .trim_end_matches('/')
            .to_string()
            + "/ws";

        self.running.store(true, Ordering::SeqCst);
        let event_tx = self.event_tx.clone();
        let running = self.running.clone();

        tokio::spawn(async move {
            while running.load(Ordering::SeqCst) {
                tracing::info!("Connecting controller WebSocket to {}", ws_url);
                match connect_async(&ws_url).await {
                    Ok((mut ws_stream, _)) => {
                        tracing::info!("WebSocket connected. Sending IDENTIFY...");
                        let identify = OutgoingWsMessage::Identify {
                            role: WsRole::Controller,
                            device_id: device_id.clone(),
                            auth_token: auth_token.clone(),
                            client_token: None,
                        };

                        if let Ok(json_str) = serde_json::to_string(&identify) {
                            if let Err(e) = ws_stream.send(Message::Text(json_str.into())).await {
                                tracing::warn!("Failed to send IDENTIFY: {}", e);
                            }
                        }

                        while running.load(Ordering::SeqCst) {
                            tokio::select! {
                                msg = ws_stream.next() => {
                                    match msg {
                                        Some(Ok(Message::Text(text))) => {
                                            tracing::debug!("Received WS message: {}", text);
                                            match serde_json::from_str::<IncomingWsMessage>(&text) {
                                                Ok(parsed) => {
                                                    let _ = event_tx.send(parsed);
                                                }
                                                Err(e) => {
                                                    tracing::debug!("Unrecognized WS message: {} ({})", text, e);
                                                }
                                            }
                                        }
                                        Some(Ok(Message::Ping(p))) => {
                                            let _ = ws_stream.send(Message::Pong(p)).await;
                                        }
                                        Some(Ok(Message::Close(_))) | None => {
                                            tracing::warn!("WebSocket closed by server");
                                            break;
                                        }
                                        Some(Err(e)) => {
                                            tracing::warn!("WebSocket stream error: {}", e);
                                            break;
                                        }
                                        _ => {}
                                    }
                                }
                            }
                        }
                    }
                    Err(e) => {
                        tracing::warn!("Failed to connect WebSocket: {}. Retrying in 5s...", e);
                    }
                }

                if running.load(Ordering::SeqCst) {
                    tokio::time::sleep(Duration::from_secs(5)).await;
                }
            }
        });

        Ok(())
    }
}
