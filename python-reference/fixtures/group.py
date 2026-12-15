from brokoli import Map, Pipeline, code, group, sink_db, source_db, transform
from brokoli.ir import ir_digest, render_ir


with Pipeline("Mapped groups", pipeline_id="mapped-groups") as pipeline:
    tables = source_db(
        "Tables",
        query="SELECT table_name FROM information_schema.tables",
        conn_id="warehouse",
    )
    with group(
        "Per table",
        map=Map(over=tables, key="table_name", on_item_failure="continue"),
        collect="union",
    ) as per_table:
        read = code("Read", script="output_data = {'columns': ['table_name'], 'rows': rows}")
        transform("Shape", input=read, rules=[{"type": "rename", "mapping": {"a": "b"}}])
    sink_db("Sink one", input=per_table, table="all_tables", conn_id="warehouse")

    parts = source_db("Parts", query="SELECT part FROM parts", conn_id="warehouse")
    with group("Per partition", map=Map(over=parts, key="part"), collect="list") as per_part:
        code("Load", script="output_data = {'columns': ['part'], 'rows': rows}")
    sink_db("Sink two", input=per_part, table="all_parts", conn_id="warehouse")


payload = pipeline.to_json()
print(render_ir(payload), end="")
print("DIGEST", ir_digest(payload))
