-- The sessions a logout has ended (docs/datenformat.md): per user the number of logouts. A session cookie carries
-- the number it was made with in its name and is refused once the user has logged out since. Not in a backup and
-- not replaced by a restore, so that a restore does not bring an ended session back.
create table if not exists session_epochs (
    username varchar(255) primary key,
    epoch bigint not null
);
