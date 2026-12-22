$ErrorActionPreference='Stop'
foreach($pair in 'postgres pgvector/pgvector:pg16','broker rabbitmq:4-alpine','redis redis:7-alpine','runtime eclipse-temurin:21-jre-alpine'){
    $label,$image=$pair.Split(' ')
    $file="target/image-$label.log"
    if($label -eq 'postgres'){$run='RUN apt-get update && apt-get -y upgrade && apt-get clean'}
    else{$run='RUN apk upgrade --no-cache';if($label -eq 'runtime'){$run+=' && apk add --no-cache curl'}}
    if($label -eq 'postgres'){
        $run+="`n"+'RUN command -v setpriv && grep -q "exec gosu postgres " /usr/local/bin/docker-entrypoint.sh && sed -i "s/exec gosu postgres /exec setpriv --reuid=postgres --regid=postgres --init-groups -- /" /usr/local/bin/docker-entrypoint.sh && rm /usr/local/bin/gosu'
    }
    "FROM $image`n$run" | docker build --pull --progress=plain -t "pilot10/${label}:candidate" - *> $file
    if($LASTEXITCODE){Write-Warning "$label failed. Check $file"}
}
