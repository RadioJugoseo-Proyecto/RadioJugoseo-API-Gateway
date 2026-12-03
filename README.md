# Radio Jugoseo — API Gateway

Punto de entrada REST para el frontend React. Java 17, Spring Boot 4.1.3 y Spring Cloud Gateway Server Web MVC 2025.1.5. Puerto 8080. No utiliza una base de datos ni emite tokens; transmite el encabezado Authorization y los microservicios aplican autenticación y autorización.

## Rutas

| Prefijo | Destino predeterminado | Variable de entorno opcional |
|---|---|---|
| `/api/v1/auth/**` | http://localhost:8081 | `GATEWAY_USUARIOS_URI` |
| `/api/v1/usuarios/**` | http://localhost:8081 | `GATEWAY_USUARIOS_URI` |
| `/api/v1/programas/**` | http://localhost:8082 | `GATEWAY_PROGRAMAS_URI` |
| `/api/v1/transmisiones/**` | http://localhost:8082 | `GATEWAY_PROGRAMAS_URI` |
| `/api/v1/productos/**` | http://localhost:8083 | `GATEWAY_TIENDA_URI` |
| `/api/v1/carrito/**` | http://localhost:8083 | `GATEWAY_TIENDA_URI` |
| `/api/v1/pedidos/**` | http://localhost:8083 | `GATEWAY_TIENDA_URI` |

CORS admite `http://localhost:5173` y `http://127.0.0.1:5173`, métodos GET, POST, PUT, PATCH, DELETE y OPTIONS, y encabezados Authorization y Content-Type. La configuración corresponde al entorno de desarrollo local.

## Ejecución

Arrancar Usuarios, Programas y Tienda según sus README; desde la raíz del Gateway:

```powershell
.\mvnw.cmd spring-boot:run
```

El frontend utiliza `http://localhost:8080`. Las interfaces Swagger se consultan directamente en 8081, 8082 y 8083.

## Testing

```powershell
.\mvnw.cmd clean verify
```

JUnit, Spring Boot Test, servidores HTTP simulados en puertos temporales y JaCoCo. Las pruebas no dependen de los microservicios reales ni de MySQL. Comprueban siete rutas, propagación de métodos, cuerpo y Authorization, CORS, errores y servicio no disponible.

Última ejecución validada: 14 pruebas aprobadas en 2 clases, 100 % de instrucciones, líneas y métodos de las dos clases Java propias; ramas no aplicables. El informe no mide el código interno de Spring Cloud ni sustituye las pruebas de rutas. Reportes `target/site/jacoco` y `target/surefire-reports`.

Regresión real: los tres endpoints públicos respondieron HTTP 200; usuarios, carrito y pedidos sin JWT respondieron HTTP 401; CORS PATCH respondió HTTP 200.
