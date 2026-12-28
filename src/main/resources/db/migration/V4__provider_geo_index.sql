
create index if not exists idx_providers_lat_lng
    on providers (lat, lng);

