#!/usr/bin/env python3
"""Resumen de cobertura (JaCoCo) en Markdown para el resumen del job de GitHub Actions (B-4).

Uso: python3 .github/scripts/resumen_cobertura.py target/site/jacoco/jacoco.csv >> "$GITHUB_STEP_SUMMARY"

Solo informa: nunca falla el job (si no hay informe, lo dice y termina bien). Agrupa por paquete y destaca los paquetes
criticos (dinero, inscripciones, inventario, suscripciones, seguridad y aislamiento entre clubes), donde se fijaran los
minimos cuando haya una primera medicion.
"""
import csv
import sys
from collections import defaultdict

PREFIJO = "com.varcal.cheermanager."
CRITICOS = [
    "Service.Financiero",
    "Service.Org_dep",
    "Service.Inventario",
    "Service.Clubes",
    "security",
    "Tenant",
]


def pct(cubierto, perdido):
    total = cubierto + perdido
    return None if total == 0 else 100.0 * cubierto / total


def fmt(valor):
    return "-" if valor is None else f"{valor:.1f} %"


def leer(ruta):
    paquetes = defaultdict(lambda: [0, 0, 0, 0])  # lineas cubiertas, perdidas, ramas cubiertas, perdidas
    with open(ruta, newline="", encoding="utf-8") as f:
        for fila in csv.DictReader(f):
            corto = "(raiz)" if fila["PACKAGE"] == PREFIJO.rstrip(".") else fila["PACKAGE"].removeprefix(PREFIJO)
            p = paquetes[corto]
            p[0] += int(fila["LINE_COVERED"])
            p[1] += int(fila["LINE_MISSED"])
            p[2] += int(fila["BRANCH_COVERED"])
            p[3] += int(fila["BRANCH_MISSED"])
    return paquetes


def sumar(paquetes, filtro):
    total = [0, 0, 0, 0]
    for nombre, p in paquetes.items():
        if filtro(nombre):
            total = [a + b for a, b in zip(total, p)]
    return total


def fila(nombre, p):
    return (f"| {nombre} | {p[0] + p[1]} | {fmt(pct(p[0], p[1]))} "
            f"| {p[2] + p[3]} | {fmt(pct(p[2], p[3]))} |")


def main(ruta):
    try:
        paquetes = leer(ruta)
    except FileNotFoundError:
        print("## Cobertura (JaCoCo)\n\nNo hay informe de cobertura (las pruebas no llegaron a terminar).")
        return
    if not paquetes:
        print("## Cobertura (JaCoCo)\n\nEl informe esta vacio.")
        return

    cabecera = "| Paquete | Lineas | % lineas | Ramas | % ramas |\n|---|---:|---:|---:|---:|"
    print("## Cobertura de pruebas (JaCoCo)\n")
    print("Solo informa; todavia no bloquea el CI. Las ramas indican si se probaron el \"si\" y el \"no\" de cada decision.\n")
    print("**Total**\n")
    print(cabecera)
    print(fila("todo el proyecto", sumar(paquetes, lambda n: True)))
    print("\n**Paquetes criticos** (incluye subpaquetes)\n")
    print(cabecera)
    for c in CRITICOS:
        print(fila(c, sumar(paquetes, lambda n, c=c: n == c or n.startswith(c + "."))))
    print("\n<details><summary>Todos los paquetes (de menor a mayor % de lineas)</summary>\n")
    print(cabecera)
    ordenados = sorted(paquetes.items(), key=lambda kv: (pct(kv[1][0], kv[1][1]) is None, pct(kv[1][0], kv[1][1]) or 0))
    for nombre, p in ordenados:
        print(fila(nombre, p))
    print("\n</details>")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "target/site/jacoco/jacoco.csv")
