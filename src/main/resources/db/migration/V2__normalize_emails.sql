-- Desde ahora los emails se guardan en minúsculas (EmailAddresses): se convierten los ya registrados.
-- Si dos cuentas solo se distinguieran por las mayúsculas, el UNIQUE detiene la migración a propósito:
-- unirlas es una decisión manual.
UPDATE users SET email = lower(email) WHERE email <> lower(email);
