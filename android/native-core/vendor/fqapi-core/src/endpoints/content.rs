//! `content` endpoint.

use futures::future::BoxFuture;
use serde_json::{json, Map, Value};

use crate::endpoints::base::{dragon_read_headers, Upstream, UpstreamMode, UpstreamRequestSpec};
use crate::endpoints::dhcontent::fetch_novel_reader_content;
use crate::endpoints::full::get_chapters;
use crate::endpoints::{Ctx, Params, Server};
use crate::error::{ApiError, ApiResult};

const CONTENT_FULL_URL: &str = "https://reading.snssdk.com/reading/reader/full/v/";
const CONTENT_BATCH_URL: &str =
    "https://api5-normal-sinfonlineb.fqnovel.com/reading/reader/batch_full/v";

fn build_content_url(item_id: &str, api_type: &str) -> String {
    if api_type == "full" {
        format!(
            "{CONTENT_FULL_URL}?aid=1967&app_name=novelapp&channel=0&device_platform=android&device_id={{device_id}}&device_type=Honor10&item_id={item_id}&os_version=0&version_code=66.9"
        )
    } else {
        format!(
            "{CONTENT_BATCH_URL}?aid=1967&app_name=novelapp&channel=0&device_platform=android&device_id={{device_id}}&device_type=Honor10&os_version=0&version_code=66.9&book_id=0&item_ids={item_id}&novel_text_type=1&req_type=1"
        )
    }
}

async fn handle_single(
    ctx: &Ctx,
    item_id: &str,
    api_type: &str,
    book_id_hint: &str,
) -> ApiResult<Value> {
    let up = Upstream::new(ctx.up.clone());
    let primary = up
        .raw_with_device(&UpstreamRequestSpec {
            mode: UpstreamMode::DeviceSigned,
            raw_url: Some(build_content_url(item_id, api_type)),
            headers: dragon_read_headers(),
            ..Default::default()
        })
        .await;
    let (raw, dev) = match primary {
        Ok(v) => v,
        Err(err) => {
            return match fallback_single(ctx, item_id, book_id_hint, None).await {
                Ok(v) => Ok(v),
                Err(_) => Err(err),
            };
        }
    };

    // The primary reading endpoint has been observed answering HTTP 200 with an
    // empty body, so an unparseable response is a "no content" signal, not a
    // hard failure: fall through to the backup sources instead of returning
    // `parse upstream json: EOF`.
    let payload: Option<Value> = serde_json::from_slice(&raw).ok();
    let content = payload
        .as_ref()
        .map(content_of)
        .unwrap_or("")
        .to_string();
    if content.is_empty() {
        return fallback_single(ctx, item_id, book_id_hint, payload).await;
    }

    match crate::crypto::decrypt_upstream(&content, &dev.secret_key) {
        Ok(plain) => {
            let text = String::from_utf8_lossy(&plain).into_owned();
            match payload {
                Some(mut p) => {
                    if let Some(data) = p.get_mut("data").and_then(Value::as_object_mut) {
                        data.insert("content".to_string(), Value::String(text));
                    }
                    Ok(p)
                }
                None => crate::endpoints::util::set_content_in_place(&raw, &text),
            }
        }
        Err(err) => {
            let book_id = resolve_book_id(book_id_hint, payload.as_ref());
            match fallback_single(ctx, item_id, &book_id, payload).await {
                Ok(v) => Ok(v),
                Err(_) => Err(ApiError::Internal(format!("decrypt content: {err}"))),
            }
        }
    }
}

fn content_of(v: &Value) -> &str {
    v.get("data")
        .and_then(|d| d.get("content"))
        .and_then(|c| c.as_str())
        .unwrap_or("")
}

fn resolve_book_id(book_id_hint: &str, payload: Option<&Value>) -> String {
    if !book_id_hint.is_empty() {
        return book_id_hint.to_string();
    }
    payload
        .and_then(|p| p.get("data"))
        .and_then(|d| d.get("novel_data"))
        .and_then(|n| n.get("book_id"))
        .and_then(|b| b.as_str())
        .unwrap_or("")
        .to_string()
}

/// Backup chain for a single chapter when the primary endpoint yields no usable
/// content (empty body, business error, missing ciphertext, or a failed
/// decrypt).
///
/// 1. DH reader content: the same HTML / `picInfos` shape the primary used to
///    return, so it covers both text chapters and comics.
/// 2. CM `full` endpoint: plain text for text chapters; needs `book_id`.
///
/// If both fail, a valid primary JSON payload is passed through unchanged (so
/// upstream business errors still reach the caller); an empty primary response
/// becomes an error.
async fn fallback_single(
    ctx: &Ctx,
    item_id: &str,
    book_id: &str,
    primary: Option<Value>,
) -> ApiResult<Value> {
    if let Ok(v) = fetch_novel_reader_content(ctx, item_id).await {
        if !content_of(&v).trim().is_empty() {
            return Ok(v);
        }
    }
    if !book_id.is_empty() {
        if let Ok(full_resp) = get_chapters(ctx, book_id, &[item_id.to_string()]).await {
            if let Some(v) = full_fallback_payload(primary.as_ref(), &full_resp, item_id) {
                return Ok(v);
            }
        }
    }
    match primary {
        Some(v) => Ok(v),
        None => Err(ApiError::Internal(
            "上游正文接口返回空响应，备用正文源也不可用".to_string(),
        )),
    }
}

fn full_fallback_payload(
    primary: Option<&Value>,
    full_resp: &Value,
    item_id: &str,
) -> Option<Value> {
    let (content, title, ok) = full_item_content(full_resp, item_id);
    if !ok {
        return None;
    }
    let content = if !title.is_empty() && !content.contains(&title) {
        format!("{title}\n{content}")
    } else {
        content
    };
    // Keep metadata (novel_data, paragraphs_num) from a successful primary
    // payload, but never carry a business-error code over a fetched chapter.
    let primary_ok = primary.filter(|v| {
        v.get("code")
            .and_then(|c| c.as_i64())
            .map(|c| c == 0 || c == 200)
            .unwrap_or(true)
    });
    let mut payload = primary_ok
        .cloned()
        .unwrap_or_else(|| json!({"code": 0, "data": {}}));
    let obj = payload.as_object_mut()?;
    if !obj.get("data").map(Value::is_object).unwrap_or(false) {
        obj.insert("data".to_string(), json!({}));
    }
    let data = obj.get_mut("data").and_then(Value::as_object_mut)?;
    data.insert("content".to_string(), Value::String(content));
    if !data.contains_key("novel_data") {
        if let Some(nd) = full_resp
            .get("data")
            .and_then(|d| d.get("item_infos"))
            .and_then(|i| i.get(item_id))
            .and_then(|item| item.get("novel_data"))
        {
            data.insert("novel_data".to_string(), nd.clone());
        }
    }
    if !data.contains_key("title") && !title.is_empty() {
        data.insert("title".to_string(), Value::String(title));
    }
    Some(payload)
}

/// `fullItemContent`.
pub fn full_item_content(v: &Value, item_id: &str) -> (String, String, bool) {
    let item = match v
        .get("data")
        .and_then(|d| d.get("item_infos"))
        .and_then(|i| i.get(item_id))
    {
        Some(i) => i,
        None => return (String::new(), String::new(), false),
    };
    let content = item
        .get("content")
        .and_then(|c| c.as_str())
        .unwrap_or("")
        .to_string();
    let title = item
        .get("title")
        .and_then(|t| t.as_str())
        .unwrap_or("")
        .to_string();
    let ok = !content.trim().is_empty();
    (content, title, ok)
}

async fn handle_batch(ctx: &Ctx, item_ids: &str) -> ApiResult<Value> {
    let up = Upstream::new(ctx.up.clone());
    let (raw, dev) = up
        .raw_with_device(&UpstreamRequestSpec {
            mode: UpstreamMode::DeviceSigned,
            raw_url: Some(build_content_url(item_ids, "batch")),
            headers: dragon_read_headers(),
            ..Default::default()
        })
        .await?;

    let mut root: Value = serde_json::from_slice(&raw)
        .map_err(|e| ApiError::Internal(format!("parse upstream json: {e}")))?;
    let data_map = match root.get("data").and_then(|d| d.as_object()) {
        Some(d) if !d.is_empty() => d.clone(),
        _ => return crate::endpoints::util::raw_json(&raw),
    };

    let mut out: Map<String, Value> = Map::new();
    for (id, item) in data_map {
        match item {
            Value::Object(mut m) => {
                let enc = m
                    .get("content")
                    .and_then(|c| c.as_str())
                    .unwrap_or("")
                    .to_string();
                if !enc.is_empty() {
                    if let Ok(plain) = crate::crypto::decrypt_upstream(&enc, &dev.secret_key) {
                        m.insert(
                            "content".to_string(),
                            Value::from(String::from_utf8_lossy(&plain).into_owned()),
                        );
                    }
                }
                out.insert(id, Value::Object(m));
            }
            other => {
                out.insert(id, other);
            }
        }
    }
    if let Some(root_obj) = root.as_object_mut() {
        root_obj.insert("data".to_string(), Value::Object(out));
    }
    Ok(root)
}

fn handle<'a>(ctx: &'a Ctx, params: &'a Params) -> BoxFuture<'a, ApiResult<Value>> {
    Box::pin(async move {
        let item_ids = params.get_str("item_ids");
        if item_ids.is_empty() {
            return Err(ApiError::BadRequest(
                "missing item_ids parameter".to_string(),
            ));
        }
        let api_type = crate::endpoints::util::default_val(&params.get_str("api_type"), "full");

        let batch = item_ids.contains(',') || api_type == "batch";
        if batch {
            return handle_batch(ctx, &item_ids).await;
        }
        if api_type == "novel" {
            return fetch_novel_reader_content(ctx, &item_ids).await;
        }
        handle_single(ctx, &item_ids, &api_type, &params.get_str("book_id")).await
    })
}

pub fn register(s: &mut Server) {
    s.add_route("content", handle);
}

#[cfg(test)]
mod tests {
    use super::*;

    fn full_response(content: &str, title: &str) -> Value {
        json!({
            "code": 0,
            "data": {
                "item_infos": {
                    "item-1": {
                        "title": title,
                        "content": content,
                        "novel_data": {"version": "full-version", "book_id": "book-1"}
                    }
                }
            }
        })
    }

    #[test]
    fn full_fallback_keeps_metadata_from_a_successful_primary_payload() {
        let primary = json!({
            "code": 0,
            "data": {
                "novel_data": {"version": "primary-version", "book_id": "book-1"},
                "paragraphs_num": 12
            }
        });
        let full = full_response("正文", "第一章");
        let out = full_fallback_payload(Some(&primary), &full, "item-1").expect("payload");
        assert_eq!(out["code"], 0);
        assert_eq!(out["data"]["content"], "第一章\n正文");
        assert_eq!(out["data"]["novel_data"]["version"], "primary-version");
        assert_eq!(out["data"]["paragraphs_num"], 12);
    }

    #[test]
    fn full_fallback_never_carries_a_business_error_code_over_a_chapter() {
        let primary = json!({"code": 1021001, "message": "no such book", "data": {}});
        let full = full_response("第一章\n正文", "第一章");
        let out = full_fallback_payload(Some(&primary), &full, "item-1").expect("payload");
        assert_eq!(out["code"], 0);
        assert_eq!(out["data"]["content"], "第一章\n正文");
        assert_eq!(out["data"]["novel_data"]["version"], "full-version");
        assert!(out.get("message").is_none());
    }

    #[test]
    fn full_fallback_rejects_empty_content() {
        let full = full_response("   ", "第一章");
        assert!(full_fallback_payload(None, &full, "item-1").is_none());
    }

    #[test]
    fn book_id_prefers_the_caller_hint_then_primary_metadata() {
        let primary = json!({"data": {"novel_data": {"book_id": "book-1"}}});
        assert_eq!(resolve_book_id("hint", Some(&primary)), "hint");
        assert_eq!(resolve_book_id("", Some(&primary)), "book-1");
        assert_eq!(resolve_book_id("", None), "");
    }
}
