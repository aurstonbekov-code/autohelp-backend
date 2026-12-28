create index if not exists idx_providers_lat_lng
    on providers (lat, lng)
    where lat is not null and lng is not null;
