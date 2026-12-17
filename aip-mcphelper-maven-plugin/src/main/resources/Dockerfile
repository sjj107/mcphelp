# Dockerfile
FROM fnproject/fn-java-fdk:jre17-1.0.201
WORKDIR /function
COPY lib/*.jar /function/app/
COPY conf/. /function/app/resources/
ENTRYPOINT ["/usr/local/openjdk-17/bin/java","-XX:-UsePerfData","-XX:+UseSerialGC","-Xshare:auto","-Djava.awt.headless=true","-Djava.library.path=/function/runtime/lib","--add-exports=java.security.jgss/sun.security.krb5=ALL-UNNAMED","-cp","/function/app/*:/function/runtime/*:/function/app:/function/app/resources","com.fnproject.fn.runtime.EntryPoint"]
CMD ["com.fh.aip.mcphelper.Function::handleRequest"]