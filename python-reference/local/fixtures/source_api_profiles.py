from brokoli import Pipeline, high_throughput, public_api_safe, source_api, strict, union
from brokoli.ir import ir_digest, render_ir
from brokoli.pagination import cursor_pages, numbered_pages, offset_pages

URL = "https://api.example.com/items"

with Pipeline("Profiles", pipeline_id="profiles") as p:
    safe = source_api("Safe", url=URL, profile=public_api_safe())
    safe_cursor = source_api("Safe cursor", url=URL, profile=public_api_safe(), pagination=cursor_pages("next", "after"))
    fast = source_api("Fast", url=URL, profile=high_throughput(requests_per_second=20), pagination=numbered_pages("page"))
    stepwise = source_api("Strict", url=URL, profile=strict(), pagination=offset_pages(page_size=100))
    stepwise_cursor = source_api("Strict cursor", url=URL, profile=strict(), pagination=cursor_pages("next", "after"))
    safe_changed = source_api(
        "Safe changed",
        url=URL,
        profile=public_api_safe(requests_per_second=0.5, max_concurrency=4, checkpoint_every=50),
        pagination=offset_pages(page_size=100),
        retries=5,
        retry_delay=250,
        timeout=90,
        pool="api",
    )
    fast_changed = source_api(
        "Fast changed",
        url=URL,
        execution_profile=high_throughput(requests_per_second=20, max_concurrency=3, checkpoint_every=5),
        pagination=offset_pages(page_size=100).with_execution(
            max_concurrency=6, page_max_retries=1, page_retry_backoff="linear"
        ),
        retries=1,
        retry_backoff="fixed",
    )
    strict_changed = source_api(
        "Strict changed",
        url=URL,
        profile=strict(requests_per_second=2.5, checkpoint_every=20),
        pagination=numbered_pages("page").with_execution(max_concurrency=2),
        timeout=10,
    )
    union("All", safe, safe_cursor, fast, stepwise, stepwise_cursor, safe_changed, fast_changed, strict_changed)

print(render_ir(p.to_json()), end="")
print("DIGEST " + ir_digest(p.to_json()))
