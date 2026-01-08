FROM openjdk:8
WORKDIR /online-examination-system
ADD online-examination-system-1.0.jar /online-examination-system
EXPOSE 8080
ENTRYPOINT ["java","-jar"]
CMD ["online-examination-system-1.0.jar"]