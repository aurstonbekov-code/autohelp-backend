alter table providers
    add column if not exists verification_status varchar(20) not null default 'pending';

create index if not exists idx_providers_verification_status
    on providers (verification_status);
