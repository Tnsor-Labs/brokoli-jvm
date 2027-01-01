from brokoli import Pipeline, bash, call, dbt, plugin
from brokoli.ir import ir_digest, render_ir

with Pipeline("Nightly jobs", pipeline_id="nightly-jobs") as p:
    bash("Vacuum", command="vacuum.sh")
    dbt("Models", project_dir="/dbt")
    plugin("Refresh", "acme_refresh", kind="action", config={"conn_id": "acme"})
    call("Orders", "load-orders", retries=3, retry_backoff="linear")

print(render_ir(p.to_json()), end="")
print("DIGEST " + ir_digest(p.to_json()))
