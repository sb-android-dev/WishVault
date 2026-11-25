-- Firebase ID tokens carry an email only when the sign-in provider shares one. Google always
-- does, but storing NULL is more honest than an empty string if another provider is added.
ALTER TABLE users ALTER COLUMN email DROP NOT NULL;
