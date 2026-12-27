from brokoli import Map, Pipeline, source_api, source_file, union
from brokoli.ir import ir_digest, render_ir

URL = "https://api.example.com/items"

with Pipeline("Responses", pipeline_id="responses") as p:
    total = source_api(
        "Total",
        url="/items/search",
        method="POST",
        response="scalar",
        value_path="meta.total",
        headers={"X-Api-Key": "${secret.items_key}", "Accept": "application/json"},
        params={"status": "active"},
        body={"query": "{ items { total } }", "limit": 1},
        conn_id="items_api",
        source_type="rest",
        retries=2,
        retry_backoff="fixed",
        retry_delay=1500,
        timeout=45,
        pool="api",
    )
    count = source_api("Count", url=URL + "/count", response="scalar")
    first = source_api("First", url=URL, response="scalar", value_path="0")
    customers = source_file("Customers", path="/data/customers.csv")
    balance = source_api(
        "Balance",
        url="https://api.example.com/customers/${item.id}",
        response="scalar",
        value_path="balance",
        map=Map(over=customers, key="id", max_parallel=2),
    )
    union("Values", total, count, first, balance)
    logo = source_api("Logo", url="https://example.com/logo.png", response="artifact")
    export = source_api(
        "Export",
        url="/items/export",
        method="POST",
        response="artifact",
        headers={"Accept": "application/zip"},
        params={"format": "zip"},
        body=["a", 1],
        conn_id="items_api",
        source_type="rest",
        retries=1,
        timeout=300,
        pool="api",
        node_key="export",
    )
    union("Files", logo, export)

print(render_ir(p.to_json()), end="")
print("DIGEST " + ir_digest(p.to_json()))
