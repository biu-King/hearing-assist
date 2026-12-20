$ErrorActionPreference = "SilentlyContinue"
$jar = "d:\hearing-assist-backend\hearing-assist-backend-system\target\hearing-assist-backend-0.0.1-SNAPSHOT.jar"
$log = "d:\hearing-assist-backend\docs\_run_out.log"
& java -jar $jar *> $log
