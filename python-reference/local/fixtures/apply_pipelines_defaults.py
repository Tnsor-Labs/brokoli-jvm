from brokoli import Pipeline, apply_pipelines, source_db
from brokoli.ir import ir_digest, render_ir

with Pipeline("Table loads", pipeline_id="table-loads") as p:
    definitions = source_db("Definitions", query="SELECT key, pipeline FROM table_loads", conn_id="catalog")
    apply_pipelines("Apply", definitions)

print(render_ir(p.to_json()), end="")
print("DIGEST " + ir_digest(p.to_json()))
