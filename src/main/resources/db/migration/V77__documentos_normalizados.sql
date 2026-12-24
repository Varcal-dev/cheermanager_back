-- 2.6 (P2): "1.117.500", "1 117 500" y "1117500" son el mismo documento. El codigo ahora guarda siempre el documento sin
-- puntos, comas ni espacios; esta migracion normaliza los que ya estaban guardados.
-- No toca los que chocarian: si dos fichas del mismo club darian el mismo documento normalizado (o ya existe una con ese
-- valor) se dejan como estan y se resuelven a mano. Para verlos despues de migrar:
--   SELECT club_id, REPLACE(REPLACE(REPLACE(numero_documento,' ',''),'.',''),',','') AS normal, COUNT(*)
--   FROM personas GROUP BY club_id, normal HAVING COUNT(*) > 1;   (idem acudientes)

UPDATE personas p
JOIN (SELECT club_id,
             REPLACE(REPLACE(REPLACE(numero_documento, ' ', ''), '.', ''), ',', '') AS normal,
             COUNT(*) AS n
      FROM personas
      WHERE numero_documento IS NOT NULL
      GROUP BY club_id, normal) g
  ON g.club_id = p.club_id
 AND g.normal = REPLACE(REPLACE(REPLACE(p.numero_documento, ' ', ''), '.', ''), ',', '')
SET p.numero_documento = g.normal
WHERE p.numero_documento REGEXP '[ .,]'
  AND g.normal <> ''
  AND g.n = 1;

UPDATE acudientes a
JOIN (SELECT club_id,
             REPLACE(REPLACE(REPLACE(numero_documento, ' ', ''), '.', ''), ',', '') AS normal,
             COUNT(*) AS n
      FROM acudientes
      WHERE numero_documento IS NOT NULL
      GROUP BY club_id, normal) g
  ON g.club_id = a.club_id
 AND g.normal = REPLACE(REPLACE(REPLACE(a.numero_documento, ' ', ''), '.', ''), ',', '')
SET a.numero_documento = g.normal
WHERE a.numero_documento REGEXP '[ .,]'
  AND g.normal <> ''
  AND g.n = 1;
