-- Money lines can be added, never edited or removed (protects against mistakes in code or by hand).
create function forbid_change() returns trigger language plpgsql as $$
begin
  raise exception 'settlements are append-only';
end $$;

create trigger settlements_no_edit before update or delete on settlements
  for each row execute function forbid_change();
create trigger settlements_no_truncate before truncate on settlements
  for each statement execute function forbid_change();
